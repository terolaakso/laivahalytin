package fi.pp.tee.laivahalytin.service

import android.content.Context
import android.util.Log
import fi.pp.tee.laivahalytin.data.database.AlertHistoryDao
import fi.pp.tee.laivahalytin.data.database.AppSettingsDao
import fi.pp.tee.laivahalytin.data.database.BlockedShipDao
import fi.pp.tee.laivahalytin.data.database.NearbyShipDao
import fi.pp.tee.laivahalytin.data.database.PortCallDao
import fi.pp.tee.laivahalytin.data.database.PortDao
import fi.pp.tee.laivahalytin.data.database.ProximityTrackingDao
import fi.pp.tee.laivahalytin.data.model.AlertHistory
import fi.pp.tee.laivahalytin.data.model.NearbyShip
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.model.ProximityTracking
import fi.pp.tee.laivahalytin.data.repository.LocationRepository
import fi.pp.tee.laivahalytin.data.repository.ShipRepository
import fi.pp.tee.laivahalytin.util.GeoUtils
import fi.pp.tee.laivahalytin.util.PortCallUtils
import fi.pp.tee.laivahalytin.util.ShipMatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class AlertService(
    context: Context,
    private val portCallDao: PortCallDao,
    private val alertHistoryDao: AlertHistoryDao,
    private val appSettingsDao: AppSettingsDao,
    private val nearbyShipDao: NearbyShipDao,
    portDao: PortDao,
    private val blockedShipDao: BlockedShipDao,
    private val proximityTrackingDao: ProximityTrackingDao,
    private val shipRepository: ShipRepository
) {

    private val notificationService = NotificationService(context, portDao, appSettingsDao)
    private val locationRepository =
        LocationRepository(context, appSettingsDao, nearbyShipDao, shipRepository)

    companion object {
        private const val TAG = "AlertService"
        private val PROXIMITY_REALERT_GRACE_MS = TimeUnit.HOURS.toMillis(1)
    }

    /**
     * The only path that raises notifications. Runs on its own alarm chain, independent of
     * port-call polling.
     */
    suspend fun checkLocationBasedAlerts(): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            Log.d(TAG, "Starting location-based alerts polling")
            checkLocationBasedAlertsInternal()
            Log.d(TAG, "Completed location-based alerts polling")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error in location-based alerts polling: ${e.message}", e)
            Result.failure(e)
        }
    }

    private suspend fun checkLocationBasedAlertsInternal() {
        Log.d(TAG, "Starting location-based alert check")

        try {
            val appSettings = appSettingsDao.getAppSettings()
            if (appSettings == null) {
                Log.d(TAG, "No app settings found, skipping location-based alerts")
                return
            }

            // The app also runs a check at every launch, whether or not alerts are on.
            if (!appSettings.notificationsEnabled) {
                Log.d(TAG, "Notifications disabled, skipping location-based alerts")
                return
            }

            val radiusKm = appSettings.alertDistanceKm

            // A zero radius is how the user turns proximity alerts off.
            if (radiusKm <= 0.0) {
                Log.d(TAG, "Location-based alerts disabled (radius = $radiusKm km)")
                return
            }

            val currentLocation = locationRepository.getCurrentLocation(background = true)
            if (currentLocation == null) {
                Log.w(TAG, "Unable to get current location, skipping location-based alerts")
                return
            }

            // The ship the user is aboard, when its position stands in for the device's own
            val ownShipMmsi = appSettings.selectedShipMmsi.takeIf { appSettings.useShipAsLocation }

            val locationMode = if (ownShipMmsi != null) "ship (MMSI: $ownShipMmsi)" else "GPS"
            Log.d(
                TAG,
                "Using $locationMode location: ${currentLocation.first}, ${currentLocation.second}, radius: $radiusKm km"
            )

            val result = shipRepository.refreshNearbyShips(
                currentLocation.first,
                currentLocation.second,
                radiusKm,
                force = true
            )

            if (result.isFailure) {
                Log.e(TAG, "Failed to fetch ships by area: ${result.exceptionOrNull()?.message}")
                return
            }

            val nearbyShips = result.getOrNull() ?: emptyList()
            Log.d(TAG, "Found ${nearbyShips.size} ships within $radiusKm km of user location")

            proximityTrackingDao.deleteStaleTracking(
                Date(System.currentTimeMillis() - PROXIMITY_REALERT_GRACE_MS)
            )

            if (nearbyShips.isEmpty()) {
                Log.d(TAG, "No ships found within radius")
                return
            }

            val blockedShips = blockedShipDao.getAllBlockedShipsList()
            val blockedMmsis = blockedShips.map { it.mmsi }.filter { it > 0 }.toSet()
            val blockedImos = blockedShips.mapNotNull { it.imo }.filter { it > 0 }.toSet()

            for (ship in nearbyShips) {
                // Always in radius, at distance zero
                if (ship.mmsi == ownShipMmsi) {
                    Log.d(TAG, "Ship ${ship.mmsi} is the user's own location, skipping alert")
                    continue
                }
                checkShipLocationAlert(ship, currentLocation, radiusKm, blockedMmsis, blockedImos)
            }

            Log.d(TAG, "Completed location-based alert check")

        } catch (e: Exception) {
            Log.e(TAG, "Error in location-based alert check: ${e.message}", e)
        }
    }

    private suspend fun checkShipLocationAlert(
        ship: NearbyShip,
        currentLocation: Pair<Double, Double>,
        radiusKm: Double,
        blockedMmsis: Set<Long>,
        blockedImos: Set<Long>
    ) {
        try {
            if (ShipMatching.isBlocked(ship.mmsi, ship.imo ?: 0L, blockedMmsis, blockedImos)) {
                Log.d(TAG, "Ship ${ship.mmsi} is blocked, skipping alert")
                return
            }

            val distanceKm = GeoUtils.calculateDistance(
                currentLocation.first,
                currentLocation.second,
                ship.latitude,
                ship.longitude
            )

            Log.d(TAG, "Ship ${ship.mmsi} is ${String.format("%.2f", distanceKm)} km away")

            // The API filters by radius already; this re-checks against the position the
            // distances above were measured from, which may differ from the one it was given.
            if (distanceKm > radiusKm) {
                Log.d(TAG, "Ship ${ship.mmsi} is outside alert radius, skipping")
                return
            }

            val portCall = PortCallUtils.findNearestPortCallToCurrentTime(
                ship.mmsi, ship.imo ?: 0L, portCallDao
            )

            val isAlertGiven = if (portCall != null) {
                handleShipWithPortCall(ship, portCall, distanceKm)
            } else {
                Log.d(TAG, "No port calls found for ship ${ship.mmsi}")
                handleShipWithoutPortCall(ship, distanceKm)
            }

            // Tracking holds off repeats, so it must not start before there is one to repeat.
            if (isAlertGiven) {
                proximityTrackingDao.upsertTracking(
                    ProximityTracking(mmsi = ship.mmsi, lastSeenInRadiusAt = Date())
                )
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error checking location alert for ship ${ship.mmsi}: ${e.message}", e)
        }
    }

    /** @return whether the user has been alerted of this port call, now or earlier */
    private suspend fun handleShipWithPortCall(
        ship: NearbyShip,
        nearestPortCall: PortCall,
        distanceKm: Double
    ): Boolean {
        Log.d(
            TAG,
            "Found nearest port call for ship ${ship.mmsi}: ${nearestPortCall.id} at port ${nearestPortCall.portId}"
        )

        // One alert per port call: the ship stays in radius across many polls.
        val existingAlert =
            alertHistoryDao.getAlertForPortCall(nearestPortCall.id, nearestPortCall.eventType)
        if (existingAlert != null) {
            Log.d(TAG, "Alert already triggered for port call ${nearestPortCall.id}, skipping")
            return true
        }

        return triggerLocationAlertWithPortCall(ship, nearestPortCall, distanceKm)
    }

    /**
     * With no port call to dedupe against, repeat alerts are held off by
     * [PROXIMITY_REALERT_GRACE_MS] since the ship was last seen in radius. Ship name and
     * destination come from the entity, already populated by the fetch that found it.
     * @return whether the user has been alerted of this ship, now or within the grace period
     */
    private suspend fun handleShipWithoutPortCall(
        ship: NearbyShip,
        distanceKm: Double
    ): Boolean {
        Log.d(TAG, "Processing alert for ship ${ship.mmsi} without port call context")

        val previousTracking = proximityTrackingDao.getTracking(ship.mmsi)

        if (previousTracking != null) {
            val ageMs = System.currentTimeMillis() - previousTracking.lastSeenInRadiusAt.time
            if (ageMs < PROXIMITY_REALERT_GRACE_MS) {
                Log.d(
                    TAG,
                    "Skipping proximity alert for ship ${ship.mmsi} — last seen in radius ${ageMs / 1000}s ago (< ${PROXIMITY_REALERT_GRACE_MS / 1000}s)"
                )
                return true
            }
        }

        val shipName = ship.name.takeIf { it.isNotBlank() }
        val destination = ship.destination?.takeIf { it.isNotBlank() }

        Log.d(
            TAG,
            "Using stored metadata for ship ${ship.mmsi}: name='$shipName', destination='$destination'"
        )

        return triggerLocationAlertWithoutPortCall(ship, distanceKm, shipName, destination)
    }

    /** @return whether the alert was posted */
    private suspend fun triggerLocationAlertWithPortCall(
        ship: NearbyShip,
        portCall: PortCall,
        distanceKm: Double
    ): Boolean {
        return try {
            Log.i(
                TAG,
                "Triggering location alert for ship ${ship.mmsi} at ${
                    String.format(
                        Locale.getDefault(),
                        "%.2f",
                        distanceKm
                    )
                } km with port call context"
            )

            if (!notificationService.showShipAlert(portCall, distanceKm)) return false

            // Keyed by port call id — this row is what suppresses a repeat on the next poll.
            val alertHistory = AlertHistory(
                portCallId = portCall.id,
                mmsi = ship.mmsi,
                portId = portCall.portId,
                eventType = portCall.eventType,
                alertTime = Date(),
                acknowledged = false,
                estimatedTimeWhenAlerted = portCall.estimatedTime
            )
            alertHistoryDao.insertAlert(alertHistory)

            Log.i(
                TAG,
                "Location alert with port call context triggered and saved for ship ${ship.mmsi}"
            )
            true

        } catch (e: Exception) {
            Log.e(TAG, "Error triggering location alert with port call: ${e.message}", e)
            false
        }
    }

    /** @return whether the alert was posted */
    private suspend fun triggerLocationAlertWithoutPortCall(
        ship: NearbyShip,
        distanceKm: Double,
        shipName: String?,
        destination: String?,
    ): Boolean {
        return try {
            Log.i(
                TAG,
                "Triggering location alert for ship ${ship.mmsi} at ${
                    String.format(
                        Locale.getDefault(),
                        "%.2f",
                        distanceKm
                    )
                } km without port call context"
            )

            // The notification layer only speaks PortCall, so stand one up from AIS data alone.
            val displayName = shipName ?: "Alus ${ship.mmsi}"
            val displayLocation = destination ?: "Tuntematon määränpää"

            val syntheticPortCall = PortCall(
                id = "location_${ship.mmsi}_${System.currentTimeMillis()}",
                mmsi = ship.mmsi,
                shipName = displayName,
                eventType = "proximity",
                estimatedTime = Date(),
                actualTime = null,
                portId = displayLocation
            )

            if (!notificationService.showShipAlert(syntheticPortCall, distanceKm)) return false

            val alertHistory = AlertHistory(
                portCallId = syntheticPortCall.id,
                mmsi = ship.mmsi,
                portId = "LOCATION",
                eventType = "proximity",
                alertTime = Date(),
                acknowledged = false,
                estimatedTimeWhenAlerted = Date()
            )
            alertHistoryDao.insertAlert(alertHistory)

            Log.i(
                TAG,
                "Location alert without port call context triggered and saved for ship ${ship.mmsi}"
            )
            true

        } catch (e: Exception) {
            Log.e(TAG, "Error triggering location alert without port call: ${e.message}", e)
            false
        }
    }

}
