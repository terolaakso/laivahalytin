package fi.pp.tee.laivahalytin.service

import android.content.Context
import android.util.Log
import fi.pp.tee.laivahalytin.data.database.AlertHistoryDao
import fi.pp.tee.laivahalytin.data.database.AppSettingsDao
import fi.pp.tee.laivahalytin.data.database.BlockedShipDao
import fi.pp.tee.laivahalytin.data.database.NearbyShipDao
import fi.pp.tee.laivahalytin.data.database.PortCallDao
import fi.pp.tee.laivahalytin.data.database.PortDao
import fi.pp.tee.laivahalytin.data.model.AlertHistory
import fi.pp.tee.laivahalytin.data.model.NearbyShip
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.repository.LocationRepository
import fi.pp.tee.laivahalytin.data.repository.PortRepository
import fi.pp.tee.laivahalytin.data.repository.ShipRepository
import fi.pp.tee.laivahalytin.util.GeoUtils
import fi.pp.tee.laivahalytin.util.PortCallUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Locale

class AlertService(
    context: Context,
    private val portCallDao: PortCallDao,
    private val alertHistoryDao: AlertHistoryDao,
    private val appSettingsDao: AppSettingsDao,
    private val nearbyShipDao: NearbyShipDao,
    portDao: PortDao,
    private val blockedShipDao: BlockedShipDao,
    private val shipRepository: ShipRepository,
    private val portRepository: PortRepository
) {

    private val notificationService = NotificationService(context, portDao, appSettingsDao)
    private val locationRepository =
        LocationRepository(context, appSettingsDao, nearbyShipDao, shipRepository)

    companion object {
        private const val TAG = "AlertService"
    }

    /**
     * Check alerts for all ports that have monitoring enabled (combined for backwards compatibility)
     */
    suspend fun checkAllPortAlerts(): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            Log.d(TAG, "Starting combined alert check (port calls + location-based)")

            val portCallsResult = checkPortCalls()
            val locationResult = checkLocationBasedAlerts()

            Log.d(TAG, "Completed combined alert check")

            if (portCallsResult.isFailure) {
                return@withContext portCallsResult
            }
            if (locationResult.isFailure) {
                return@withContext locationResult
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error in checkAllPortAlerts: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Alarm-driven port-calls refresh — bypasses the repository throttle.
     */
    suspend fun checkPortCalls(): Result<Unit> =
        portRepository.refreshPortCalls(force = true)

    /**
     * Check location-based alerts for ships within configured radius (configurable interval)
     * This method is called separately from port calls polling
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

    /**
     * Internal method to check location-based alerts for ships within configured radius
     */
    private suspend fun checkLocationBasedAlertsInternal() {
        Log.d(TAG, "Starting location-based alert check")

        try {
            // Get app settings to check radius configuration
            val appSettings = appSettingsDao.getAppSettings()
            if (appSettings == null) {
                Log.d(TAG, "No app settings found, skipping location-based alerts")
                return
            }

            val radiusKm = appSettings.alertDistanceKm

            // Skip if radius is 0
            if (radiusKm <= 0.0) {
                Log.d(TAG, "Location-based alerts disabled (radius = $radiusKm km)")
                return
            }

            // Get current location with fresh API fetch for ship-based location
            val currentLocation = locationRepository.getCurrentLocation(lowPower = true)
            if (currentLocation == null) {
                Log.w(TAG, "Unable to get current location, skipping location-based alerts")
                return
            }

            // Log which location mode is active
            val locationMode =
                if (appSettings.useShipAsLocation && appSettings.selectedShipMmsi != null) {
                    "ship (MMSI: ${appSettings.selectedShipMmsi})"
                } else {
                    "GPS"
                }
            Log.d(
                TAG,
                "Using $locationMode location: ${currentLocation.first}, ${currentLocation.second}, radius: $radiusKm km"
            )

            // Query ships within radius from the API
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

            if (nearbyShips.isEmpty()) {
                Log.d(TAG, "No ships found within radius")
                return
            }

            for (ship in nearbyShips) {
                checkShipLocationAlert(ship, currentLocation, radiusKm)
            }

            Log.d(TAG, "Completed location-based alert check")

        } catch (e: Exception) {
            Log.e(TAG, "Error in location-based alert check: ${e.message}", e)
        }
    }

    /**
     * Check if a specific ship should trigger a location-based alert
     */
    private suspend fun checkShipLocationAlert(
        ship: NearbyShip,
        currentLocation: Pair<Double, Double>,
        radiusKm: Double
    ) {
        try {
            // Check if ship is blocked
            if (blockedShipDao.isShipBlocked(ship.mmsi)) {
                Log.d(TAG, "Ship ${ship.mmsi} is blocked, skipping alert")
                return
            }

            // Calculate actual distance to ship
            val distanceKm = GeoUtils.calculateDistance(
                currentLocation.first,
                currentLocation.second,
                ship.latitude,
                ship.longitude
            )

            Log.d(TAG, "Ship ${ship.mmsi} is ${String.format("%.2f", distanceKm)} km away")

            // Check if ship is within alert radius (should be, but double-check)
            if (distanceKm > radiusKm) {
                Log.d(TAG, "Ship ${ship.mmsi} is outside alert radius, skipping")
                return
            }

            // Find port calls for this ship in the database
            val portCall = PortCallUtils.findNearestPortCallToCurrentTime(ship.mmsi, portCallDao)

            if (portCall != null) {
                // Handle case where port call is found
                handleShipWithPortCall(ship, portCall, distanceKm)
            } else {
                // Handle case where no port call is found - use ship metadata API
                Log.d(TAG, "No port calls found for ship ${ship.mmsi}, fetching ship metadata")
                handleShipWithoutPortCall(ship, distanceKm)
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error checking location alert for ship ${ship.mmsi}: ${e.message}", e)
        }
    }

    /**
     * Handle ship alert when port call information is available
     */
    private suspend fun handleShipWithPortCall(
        ship: NearbyShip,
        nearestPortCall: PortCall,
        distanceKm: Double
    ) {
        Log.d(
            TAG,
            "Found nearest port call for ship ${ship.mmsi}: ${nearestPortCall.id} at port ${nearestPortCall.portId}"
        )

        // Check if we already have an alert for this specific port call
        val existingAlert =
            alertHistoryDao.getAlertForPortCall(nearestPortCall.id, nearestPortCall.eventType)
        if (existingAlert != null) {
            Log.d(TAG, "Alert already triggered for port call ${nearestPortCall.id}, skipping")
            return
        }

        // Trigger location-based alert with port call context
        triggerLocationAlertWithPortCall(ship, nearestPortCall, distanceKm)

        // NOTE: We don't mark ship.alertTriggered = true for port call alerts
        // because we track alert history by port call ID, and the same ship
        // might have multiple port calls that should each trigger alerts.
        // The alertTriggered flag is only used for ships without port calls.
    }

    /**
     * Handle ship alert when no port call information is available
     * Uses metadata that was already fetched and stored in the ship entity
     */
    private suspend fun handleShipWithoutPortCall(
        ship: NearbyShip,
        distanceKm: Double
    ) {
        Log.d(TAG, "Processing alert for ship ${ship.mmsi} without port call context")

        if (ship.alertTriggered) {
            Log.d(
                TAG,
                "Skipping new alert for ship ${ship.mmsi} as an alert has been already triggered."
            )
            return
        }
        // Use the name and destination that were already fetched and stored in the database
        val shipName = ship.name.takeIf { it.isNotBlank() }
        val destination = ship.destination?.takeIf { it.isNotBlank() }

        Log.d(
            TAG,
            "Using stored metadata for ship ${ship.mmsi}: name='$shipName', destination='$destination'"
        )

        // Trigger alert using the stored metadata
        triggerLocationAlertWithoutPortCall(ship, distanceKm, shipName, destination)

        // Mark ship as alert triggered to prevent repeated alerts while ship stays in range
        // This flag will be reset when the ship leaves the radius (ship gets removed from DB)
        // and re-enters (ship gets inserted as new entry)
        val updatedShip = ship.copy(alertTriggered = true)
        nearbyShipDao.updateNearbyShip(updatedShip)
    }

    /**
     * Trigger a location-based alert for a ship with port call context
     */
    private suspend fun triggerLocationAlertWithPortCall(
        ship: NearbyShip,
        portCall: PortCall,
        distanceKm: Double
    ) {
        try {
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

            // Show notification
            notificationService.showShipAlert(portCall, distanceKm)

            // Save to alert history using the port call ID to prevent duplicates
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

        } catch (e: Exception) {
            Log.e(TAG, "Error triggering location alert with port call: ${e.message}", e)
        }
    }

    /**
     * Trigger a location-based alert for a ship without port call context
     */
    private suspend fun triggerLocationAlertWithoutPortCall(
        ship: NearbyShip,
        distanceKm: Double,
        shipName: String?,
        destination: String?,
    ) {
        try {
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

            // Create a synthetic port call for notification purposes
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

            notificationService.showShipAlert(syntheticPortCall, distanceKm)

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

        } catch (e: Exception) {
            Log.e(TAG, "Error triggering location alert without port call: ${e.message}", e)
        }
    }

    /**
     * Check alerts for a specific port by port code (alarm-driven, bypasses throttle).
     */
    suspend fun checkPortAlertsByCode(portCode: String): Result<Unit> =
        portRepository.refreshPortCalls(force = true, portId = portCode)
}
