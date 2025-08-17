package fi.pp.tee.laivahalytin.service

import android.content.Context
import android.util.Log
import fi.pp.tee.laivahalytin.data.database.AlertHistoryDao
import fi.pp.tee.laivahalytin.data.database.AppSettingsDao
import fi.pp.tee.laivahalytin.data.database.BlockedShipDao
import fi.pp.tee.laivahalytin.data.database.NearbyShipDao
import fi.pp.tee.laivahalytin.data.database.PortCallDao
import fi.pp.tee.laivahalytin.data.database.PortDao
import fi.pp.tee.laivahalytin.data.database.PortSettingsDao
import fi.pp.tee.laivahalytin.data.model.AlertHistory
import fi.pp.tee.laivahalytin.data.model.NearbyShip
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.model.PortSettings
import fi.pp.tee.laivahalytin.data.repository.ShipRepository
import fi.pp.tee.laivahalytin.network.DigitrafficApiService
import fi.pp.tee.laivahalytin.network.model.ApiPortCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

class AlertService(
    context: Context,
    private val apiService: DigitrafficApiService,
    private val portSettingsDao: PortSettingsDao,
    private val portCallDao: PortCallDao,
    private val alertHistoryDao: AlertHistoryDao,
    private val appSettingsDao: AppSettingsDao,
    private val nearbyShipDao: NearbyShipDao,
    private val portDao: PortDao,
    private val blockedShipDao: BlockedShipDao
) {

    private val notificationService = NotificationService(context, portDao)
    private val locationService = LocationService(context)
    private val shipRepository = ShipRepository(nearbyShipDao, apiService, portCallDao)

    companion object {
        private const val TAG = "AlertService"

        /**
         * Generate time range strings for API calls
         * @return Pair of (fromTime, toTime) formatted for API
         */
        private fun getTimeRange(): Pair<String, String> {
            val now = Instant.now()
            val fromTime = now.minusSeconds(24 * 60 * 60) // -24 hours
            val toTime = now.plusSeconds(24 * 60 * 60)   // +24 hours

            val formatter = DateTimeFormatter.ISO_INSTANT
            return Pair(
                formatter.format(fromTime),
                formatter.format(toTime)
            )
        }
    }

    /**
     * Resolve port name from port ID, falling back to port ID if not found
     */
    private suspend fun resolvePortName(portId: String): String {
        return try {
            val port = portDao.getPort(portId)
            port?.name ?: portId
        } catch (e: Exception) {
            Log.w(TAG, "Failed to resolve port name for $portId: ${e.message}")
            portId
        }
    }

    /**
     * Fetch port calls using both ETA and ETD queries
     */
    private suspend fun fetchAllPortCalls(portId: String): List<ApiPortCall> {
        val (fromTime, toTime) = getTimeRange()

        try {
            // Make both API calls
            val etaResponse = apiService.getPortCallsByEta(portId, fromTime, toTime)
            val etdResponse = apiService.getPortCallsByEtd(portId, fromTime, toTime)

            val etaPortCalls = if (etaResponse.isSuccessful) {
                etaResponse.body()?.portCalls ?: emptyList()
            } else {
                Log.w(TAG, "Failed to fetch ETA port calls for $portId: ${etaResponse.code()}")
                emptyList()
            }

            val etdPortCalls = if (etdResponse.isSuccessful) {
                etdResponse.body()?.portCalls ?: emptyList()
            } else {
                Log.w(TAG, "Failed to fetch ETD port calls for $portId: ${etdResponse.code()}")
                emptyList()
            }

            // Combine and deduplicate port calls by some unique identifier
            val allPortCalls = (etaPortCalls + etdPortCalls).distinctBy {
                "${it.mmsi}-${it.portCallId}"
            }

            Log.d(
                TAG,
                "Fetched ${etaPortCalls.size} ETA calls, ${etdPortCalls.size} ETD calls, ${allPortCalls.size} total unique calls for $portId"
            )
            return allPortCalls

        } catch (e: Exception) {
            Log.e(TAG, "Error fetching port calls for $portId", e)
            return emptyList()
        }
    }

    /**
     * Check alerts for all ports that have monitoring enabled
     */
    suspend fun checkAllPortAlerts(): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            Log.d(TAG, "Starting alert check for all ports")

            // Get all port settings that have at least one alert enabled
            val allPortSettings = portSettingsDao.getAllPortSettings()
            val enabledPortSettings = allPortSettings.filter { settings ->
                settings.arrivalAlertEnabled || settings.departureAlertEnabled
            }

            Log.d(TAG, "Found ${enabledPortSettings.size} ports with alerts enabled")

            if (enabledPortSettings.isEmpty()) {
                Log.d(TAG, "No ports have alerts enabled, skipping check")
                return@withContext Result.success(Unit)
            }

            checkPortAlertsBatch(enabledPortSettings)

            checkLocationBasedAlerts()

            Log.d(TAG, "Completed alert check for all ports")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error in checkAllPortAlerts: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Batch process multiple ports for better database performance
     */
    private suspend fun checkPortAlertsBatch(portSettingsList: List<PortSettings>) {
        val allPortCallEntities = mutableListOf<PortCall>()
        val processedPorts = mutableSetOf<String>()

        // Fetch data for all ports and store in DB (no time-based alerts)
        for (portSettings in portSettingsList) {
            try {
                Log.d(TAG, "Processing port: ${portSettings.portId}")

                // Fetch current port calls from API
                val apiPortCalls = fetchAllPortCalls(portSettings.portId)
                Log.d(TAG, "Fetched ${apiPortCalls.size} port calls for ${portSettings.portId}")

                // Convert to database entities for batch insert (no alert processing)
                val portCallEntities =
                    convertApiPortCallsToEntities(apiPortCalls, portSettings.portId)
                allPortCallEntities.addAll(portCallEntities)
                processedPorts.add(portSettings.portId)

            } catch (e: Exception) {
                Log.e(TAG, "Error processing port ${portSettings.portId}: ${e.message}", e)
                // Continue with other ports
            }
        }

        // Batch update database for all ports at once
        if (allPortCallEntities.isNotEmpty()) {
            try {
                Log.d(
                    TAG,
                    "Performing batch database update for ${processedPorts.size} ports with ${allPortCallEntities.size} port calls"
                )

                // Clear old data for all processed ports first
                for (portId in processedPorts) {
                    portCallDao.deletePortCallsForPort(portId)
                }

                // Insert all new port calls in one batch operation
                portCallDao.insertPortCalls(allPortCallEntities)

                Log.d(TAG, "Completed batch database update")
            } catch (e: Exception) {
                Log.e(TAG, "Error in batch database update: ${e.message}", e)
            }
        }
    }

    /**
     * Convert API port calls to database entities
     */
    private fun convertApiPortCallsToEntities(
        apiPortCalls: List<ApiPortCall>,
        portId: String
    ): List<PortCall> {
        val portCallEntities = mutableListOf<PortCall>()

        for (apiPortCall in apiPortCalls) {
            val portAreaDetails = apiPortCall.portAreaDetails ?: continue
            for (portAreaDetail in portAreaDetails) {
                // Create separate entries for arrival and departure
                val arrivalTime = portAreaDetail.eta?.let { parseDate(it) }
                    ?: portAreaDetail.ata?.let { parseDate(it) }
                val departureTime = portAreaDetail.etd?.let { parseDate(it) }
                    ?: portAreaDetail.atd?.let { parseDate(it) }

                // Add arrival port call if available
                if (arrivalTime != null) {
                    portCallEntities.add(
                        PortCall(
                            id = "${apiPortCall.portCallId}_${portAreaDetail.portAreaCode}_arrival",
                            portId = portId,
                            mmsi = apiPortCall.mmsi,
                            shipName = apiPortCall.vesselName,
                            eventType = "arrival",
                            estimatedTime = arrivalTime,
                            actualTime = portAreaDetail.ata?.let { parseDate(it) },
                            portAreaCode = portAreaDetail.portAreaCode,
                            portAreaName = portAreaDetail.portAreaName,
                            prevPort = apiPortCall.prevPort,
                            nextPort = apiPortCall.nextPort
                        )
                    )
                }

                // Add departure port call if available
                if (departureTime != null) {
                    portCallEntities.add(
                        PortCall(
                            id = "${apiPortCall.portCallId}_${portAreaDetail.portAreaCode}_departure",
                            portId = portId,
                            mmsi = apiPortCall.mmsi,
                            shipName = apiPortCall.vesselName,
                            eventType = "departure",
                            estimatedTime = departureTime,
                            actualTime = portAreaDetail.atd?.let { parseDate(it) },
                            portAreaCode = portAreaDetail.portAreaCode,
                            portAreaName = portAreaDetail.portAreaName,
                            prevPort = apiPortCall.prevPort,
                            nextPort = apiPortCall.nextPort
                        )
                    )
                }
            }
        }

        return portCallEntities
    }


    /**
     * Check alerts for a specific port
     */
    private suspend fun checkPortAlerts(portSettings: PortSettings) {
        Log.d(TAG, "Checking alerts for port: ${portSettings.portId}")

        try {
            // For single port checks, use the batch method with a single port
            checkPortAlertsBatch(listOf(portSettings))
        } catch (e: Exception) {
            Log.e(
                TAG,
                "Exception while checking alerts for port ${portSettings.portId}: ${e.message}",
                e
            )
        }
    }

    /**
     * Parse date string in ISO format
     */
    private fun parseDate(dateString: String): Date? {
        return try {
            // Try parsing as ISO 8601 with timezone offset (e.g., "2025-08-09T17:10:00.000+00:00")
            val instant = Instant.parse(dateString)
            Date.from(instant)
        } catch (_: Exception) {
            try {
                // Fallback: try parsing with ZonedDateTime for various ISO formats
                val zonedDateTime = ZonedDateTime.parse(dateString)
                Date.from(zonedDateTime.toInstant())
            } catch (e2: Exception) {
                Log.w(TAG, "Failed to parse date: $dateString", e2)
                null
            }
        }
    }

    /**
     * Check location-based alerts for ships within configured radius
     */
    private suspend fun checkLocationBasedAlerts() {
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

            // Get user's current location
            val userLocation = locationService.getCurrentLocation()
            if (userLocation == null) {
                Log.w(TAG, "Unable to get user location, skipping location-based alerts")
                return
            }

            Log.d(
                TAG,
                "User location: ${userLocation.latitude}, ${userLocation.longitude}, radius: $radiusKm km"
            )

            // Query ships within radius from the API
            val result = shipRepository.refreshShipLocationsByArea(
                userLocation.latitude,
                userLocation.longitude,
                radiusKm
            )

            if (result.isFailure) {
                Log.e(TAG, "Failed to fetch ships by area: ${result.exceptionOrNull()?.message}")
                return
            }

            val nearbyShips = result.getOrNull() ?: emptyList()
            Log.d(TAG, "Found ${nearbyShips.size} ships within $radiusKm km of user location")

            val currentMmsiList = nearbyShips.map { it.mmsi }

            // Update tracking: remove ships that are no longer in radius
            if (currentMmsiList.isNotEmpty()) {
                nearbyShipDao.removeShipsNotInList(currentMmsiList)
            } else {
                nearbyShipDao.clearAllNearbyShips()
            }

            if (nearbyShips.isEmpty()) {
                Log.d(TAG, "No ships found within radius, cleared tracking table")
                return
            }

            for (ship in nearbyShips) {
                checkShipLocationAlert(ship, userLocation, radiusKm)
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
        userLocation: LocationService.UserLocation,
        radiusKm: Double
    ) {
        try {
            // Check if ship is blocked
            if (blockedShipDao.isShipBlocked(ship.mmsi)) {
                Log.d(TAG, "Ship ${ship.mmsi} is blocked, skipping alert")
                return
            }

            // Calculate actual distance to ship
            val distanceKm = locationService.calculateDistanceToShip(
                userLocation,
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
            val portCalls = portCallDao.getPortCallsByMmsi(ship.mmsi)

            if (portCalls.isNotEmpty()) {
                // Handle case where port call is found
                handleShipWithPortCall(ship, portCalls, distanceKm)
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
        portCalls: List<PortCall>,
        distanceKm: Double
    ) {
        // Find the nearest port call to current time
        val nearestPortCall = findNearestPortCallToCurrentTime(portCalls)
        if (nearestPortCall == null) {
            Log.d(TAG, "No suitable port call found for ship ${ship.mmsi}")
            return
        }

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
     * Find the nearest port call to current time by actual time or estimated time
     */
    private fun findNearestPortCallToCurrentTime(portCalls: List<PortCall>): PortCall? {
        if (portCalls.isEmpty()) return null

        val currentTime = System.currentTimeMillis()

        return portCalls.minByOrNull { portCall ->
            // Use actual time if available, otherwise estimated time
            val relevantTime = portCall.actualTime ?: portCall.estimatedTime
            if (relevantTime != null) {
                kotlin.math.abs(currentTime - relevantTime.time)
            } else {
                Long.MAX_VALUE // Put port calls without time at the end
            }
        }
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

            // Resolve port name from port ID
            val portName = resolvePortName(portCall.portId)

            // Create notification using the port call information with actual port name
            val alertPortCall = portCall.copy(
                portAreaName = "${portCall.portAreaName ?: portName} - Etäisyys sijaintiisi ${
                    String.format(
                        Locale.getDefault(),
                        "%.1f",
                        distanceKm
                    )
                } km"
            )

            // Show notification
            notificationService.showShipAlert(alertPortCall)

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
                portId = "LOCATION",
                mmsi = ship.mmsi,
                shipName = displayName,
                eventType = "proximity",
                estimatedTime = Date(),
                actualTime = null,
                portAreaCode = "AREA",
                portAreaName = "$displayLocation - Etäisyys sijaintiisi ${
                    String.format(
                        Locale.getDefault(),
                        "%.1f",
                        distanceKm
                    )
                } km"
            )

            // Show notification
            notificationService.showShipAlert(syntheticPortCall)

            // Save to alert history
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
     * Check alerts for a specific port by port code
     */
    suspend fun checkPortAlertsByCode(portCode: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            return@withContext try {
                Log.d(TAG, "Checking alerts for specific port: $portCode")

                // Get port settings for this specific port
                val portSettings = portSettingsDao.getPortSettings(portCode)
                if (portSettings == null) {
                    Log.d(TAG, "No settings found for port $portCode")
                    return@withContext Result.success(Unit)
                }

                // Check if any alerts are enabled for this port
                if (!portSettings.arrivalAlertEnabled && !portSettings.departureAlertEnabled) {
                    Log.d(TAG, "No alerts enabled for port $portCode")
                    return@withContext Result.success(Unit)
                }

                // Process this single port
                checkPortAlertsBatch(listOf(portSettings))

                Log.d(TAG, "Completed alert check for port $portCode")
                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Error checking alerts for port $portCode: ${e.message}", e)
                Result.failure(e)
            }
        }
}
