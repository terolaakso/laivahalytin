package fi.pp.tee.laivahalytin.data.repository

import android.util.Log
import fi.pp.tee.laivahalytin.data.database.AppSettingsDao
import fi.pp.tee.laivahalytin.data.database.NearbyShipDao
import fi.pp.tee.laivahalytin.data.model.NearbyShip
import fi.pp.tee.laivahalytin.data.storage.FetchTimestamps
import fi.pp.tee.laivahalytin.network.DigitrafficApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.concurrent.TimeUnit

const val MINIMUM_SPEED = 1.0

class ShipRepository(
    private val nearbyShipDao: NearbyShipDao,
    private val apiService: DigitrafficApiService,
    private val portCallDao: fi.pp.tee.laivahalytin.data.database.PortCallDao,
    private val appSettingsDao: AppSettingsDao,
    private val fetchTimestamps: FetchTimestamps
) {
    private val refreshMutex = Mutex()

    fun shouldRefreshNearbyShips(): Boolean =
        shouldFetch(fetchTimestamps, force = false, nowMs = System.currentTimeMillis())

    suspend fun refreshNearbyShips(
        latitude: Double,
        longitude: Double,
        radiusKm: Double,
        force: Boolean = false
    ): Result<List<NearbyShip>> = refreshMutex.withLock {
        val now = System.currentTimeMillis()
        if (!shouldFetch(fetchTimestamps, force, now)) {
            val ageMs = now - fetchTimestamps.lastFetchMs(FetchTimestamps.KEY_NEARBY_SHIPS)
            Log.d(
                "ShipRepository",
                "Skipping nearby-ships fetch — throttled (last fetch ${ageMs / 1000}s ago, force=$force)"
            )
            return@withLock Result.success(emptyList())
        }
        val result = refreshShipLocationsByArea(latitude, longitude, radiusKm)
        if (result.isSuccess) {
            fetchTimestamps.setLastFetchMs(FetchTimestamps.KEY_NEARBY_SHIPS, now)
        }
        result
    }

    /**
     * Generate time range for AIS location queries (last 30 minutes)
     * @return Pair of (fromTime, toTime) as epoch milliseconds for API
     */
    private fun getRecentTimeRange(): Pair<Long, Long> {
        val now = java.time.Instant.now()
        val fromTime = now.minusSeconds(30 * 60) // -30 minutes
        return Pair(fromTime.toEpochMilli(), now.toEpochMilli())
    }

    suspend fun refreshShipLocationsByArea(
        latitude: Double, longitude: Double, radiusKm: Double
    ): Result<List<NearbyShip>> = withContext(Dispatchers.IO) {
        return@withContext try {
            Log.d(
                "ShipRepository",
                "Starting to fetch ship locations by area - lat: $latitude, lon: $longitude, radius: ${radiusKm}km"
            )
            val (fromTime, toTime) = getRecentTimeRange()
            val response =
                apiService.getShipLocations(
                    latitude = latitude,
                    longitude = longitude,
                    radiusKm = radiusKm,
                    from = fromTime,
                    to = toTime
                )

            Log.d(
                "ShipRepository",
                "Ship locations by area API response received - code: ${response.code()}, successful: ${response.isSuccessful}"
            )

            if (response.isSuccessful) {
                val shipFeatures = response.body()?.features ?: emptyList()
                Log.d(
                    "ShipRepository",
                    "Successfully parsed ${shipFeatures.size} ship locations by area from API response"
                )

                // Get selected ship MMSI to exclude it from speed filtering
                val selectedShipMmsi = appSettingsDao.getSelectedShipMmsi()
                if (selectedShipMmsi != null) {
                    Log.d(
                        "ShipRepository",
                        "Selected ship MMSI $selectedShipMmsi will be kept visible even if stopped"
                    )
                }

                val ships =
                    shipFeatures.filter { ship ->
                        ship.geometry.coordinates.size >= 2 &&
                        // Keep ship if it meets minimum speed OR if it's the selected ship (used as location)
                        ((ship.properties.sog ?: 0.0) >= MINIMUM_SPEED || ship.properties.mmsi == selectedShipMmsi)
                    }.map { feature ->
                            val now = Date()
                            val mmsi = feature.properties.mmsi

                            // Try to get ship name and destination from existing port call data, then API if needed
                            val (shipName, destination) = getShipMetadataFromPortCalls(mmsi)
                                ?: fetchShipMetadataFromApi(mmsi)
                                ?: Pair("", null)

                            val existingShip = nearbyShipDao.getNearbyShip(mmsi)

                            NearbyShip(
                                mmsi = mmsi,
                                name = shipName,
                                destination = destination,
                                latitude = feature.geometry.coordinates[1],
                                longitude = feature.geometry.coordinates[0],
                                lastUpdated = Date(
                                    feature.properties.timestampExternal ?: now.time
                                ),
                                firstSeenTime = existingShip?.firstSeenTime ?: now,
                                lastSeenTime = now,
                                alertTriggered = existingShip?.alertTriggered ?: false
                            )
                        }

                nearbyShipDao.insertNearbyShips(ships)

                // Drop ships that are no longer in the response (moved out of radius,
                // stopped, etc.) so the table reflects the latest fetch. Preserve the
                // selected ship if any — it doubles as a location reference.
                val keepMmsis = keepMmsisAfterFetch(ships, selectedShipMmsi)
                if (keepMmsis.isNotEmpty()) {
                    nearbyShipDao.removeShipsNotInList(keepMmsis)
                } else {
                    nearbyShipDao.clearAllNearbyShips()
                }

                Result.success(ships)
            } else {
                val errorMsg =
                    "Failed to fetch ship locations by area: HTTP ${response.code()} - ${response.message()}"
                Log.e("ShipRepository", errorMsg)

                val errorBody = response.errorBody()?.string()
                if (!errorBody.isNullOrEmpty()) {
                    Log.e(
                        "ShipRepository",
                        "Error response body for ship locations by area: $errorBody"
                    )
                }

                Result.failure(Exception(errorMsg))
            }
        } catch (e: Exception) {
            Log.e(
                "ShipRepository",
                "Exception occurred while fetching ship locations by area: ${e.message}",
                e
            )
            Result.failure(e)
        }
    }

    suspend fun refreshShipLocationByMmsi(
        mmsi: Long
    ): Result<NearbyShip?> = withContext(Dispatchers.IO) {
        return@withContext try {
            Log.d("ShipRepository", "Starting to fetch ship location for MMSI $mmsi")
            val (fromTime, toTime) = getRecentTimeRange()
            val response =
                apiService.getShipLocations(
                    mmsi = mmsi.toString(),
                    from = fromTime,
                    to = toTime
                )

            Log.d(
                "ShipRepository",
                "Ship location for MMSI $mmsi API response received - code: ${response.code()}, successful: ${response.isSuccessful}"
            )

            if (response.isSuccessful) {
                val shipFeatures = response.body()?.features ?: emptyList()
                Log.d(
                    "ShipRepository",
                    "Successfully parsed ${shipFeatures.size} ship location(s) for MMSI $mmsi from API response"
                )

                // Find the ship with matching MMSI
                val targetShip = shipFeatures.find { it.properties.mmsi == mmsi && it.geometry.coordinates.size >= 2 }
                if (targetShip != null) {
                    val now = Date()

                    // Try to get ship name and destination from existing port call data, then API if needed
                    val (shipName, destination) = getShipMetadataFromPortCalls(mmsi)
                        ?: fetchShipMetadataFromApi(mmsi)
                        ?: Pair("", null)

                    val existingShip = nearbyShipDao.getNearbyShip(mmsi)

                    val ship = NearbyShip(
                        mmsi = mmsi,
                        name = shipName,
                        destination = destination,
                        latitude = targetShip.geometry.coordinates[1],
                        longitude = targetShip.geometry.coordinates[0],
                        lastUpdated = Date(
                            targetShip.properties.timestampExternal ?: now.time
                        ),
                        firstSeenTime = existingShip?.firstSeenTime ?: now,
                        lastSeenTime = now,
                        alertTriggered = existingShip?.alertTriggered ?: false
                    )

                    nearbyShipDao.insertNearbyShip(ship)
                    Log.d(
                        "ShipRepository",
                        "Successfully refreshed ship $mmsi at ${ship.latitude}, ${ship.longitude}"
                    )

                    Result.success(ship)
                } else {
                    Log.w("ShipRepository", "Ship with MMSI $mmsi not found in API response")
                    Result.success(null)
                }
            } else {
                val errorMsg =
                    "Failed to fetch ship location for MMSI $mmsi: HTTP ${response.code()} - ${response.message()}"
                Log.e("ShipRepository", errorMsg)

                val errorBody = response.errorBody()?.string()
                if (!errorBody.isNullOrEmpty()) {
                    Log.e(
                        "ShipRepository",
                        "Error response body for ship MMSI $mmsi: $errorBody"
                    )
                }

                Result.failure(Exception(errorMsg))
            }
        } catch (e: Exception) {
            Log.e(
                "ShipRepository",
                "Exception occurred while fetching ship location for MMSI $mmsi: ${e.message}",
                e
            )
            Result.failure(e)
        }
    }

    /**
     * Try to get ship name and destination from existing port call data
     */
    private suspend fun getShipMetadataFromPortCalls(mmsi: Long): Pair<String, String?>? {
        return try {
            val portCalls = portCallDao.getPortCallsByMmsi(mmsi)
            // Get the most recent port call with a non-empty ship name
            val portCall = portCalls.firstOrNull { it.shipName.isNotBlank() }
            if (portCall != null) {
                // We don't have destination in port calls, so return null for destination
                Pair(portCall.shipName, null)
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w("ShipRepository", "Error getting ship metadata from port calls for MMSI $mmsi", e)
            null
        }
    }

    /**
     * Try to fetch ship name and destination from API metadata
     */
    private suspend fun fetchShipMetadataFromApi(mmsi: Long): Pair<String, String?>? {
        return try {
            Log.d("ShipRepository", "Fetching ship metadata from API for MMSI $mmsi")
            val response = apiService.getShipMetadata(mmsi.toString())

            if (response.isSuccessful) {
                val metadata = response.body()
                if (metadata?.name?.isNotBlank() == true) {
                    Log.d(
                        "ShipRepository",
                        "Successfully fetched ship metadata for MMSI $mmsi: name='${metadata.name}', destination='${metadata.destination}'"
                    )
                    return Pair(metadata.name, metadata.destination.takeIf { it.isNotBlank() })
                }
            } else {
                Log.w(
                    "ShipRepository",
                    "Failed to fetch ship metadata for MMSI $mmsi: ${response.code()}"
                )
            }
            null
        } catch (e: Exception) {
            Log.w("ShipRepository", "Error fetching ship metadata from API for MMSI $mmsi", e)
            null
        }
    }

    companion object {
        private val THROTTLE_MS = TimeUnit.MINUTES.toMillis(5)

        fun shouldFetch(ts: FetchTimestamps, force: Boolean, nowMs: Long): Boolean {
            if (force) return true
            val last = ts.lastFetchMs(FetchTimestamps.KEY_NEARBY_SHIPS)
            return nowMs - last >= THROTTLE_MS
        }

        // MMSIs to retain in nearby_ships after a successful area fetch:
        // the freshly returned set, plus the user-selected ship if any so that a
        // ship used as the location reference isn't pruned when it leaves the radius.
        fun keepMmsisAfterFetch(
            freshShips: List<NearbyShip>,
            selectedMmsi: Long?
        ): List<Long> {
            val keep = freshShips.map { it.mmsi }.toMutableList()
            if (selectedMmsi != null && !keep.contains(selectedMmsi)) {
                keep.add(selectedMmsi)
            }
            return keep
        }
    }
}
