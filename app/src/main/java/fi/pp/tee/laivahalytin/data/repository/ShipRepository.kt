package fi.pp.tee.laivahalytin.data.repository

import android.util.Log
import fi.pp.tee.laivahalytin.data.database.ShipLocationDao
import fi.pp.tee.laivahalytin.data.model.ShipLocation
import fi.pp.tee.laivahalytin.network.DigitrafficApiService
import fi.pp.tee.laivahalytin.network.model.ApiPortCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant.now
import java.time.format.DateTimeFormatter
import java.util.Date

const val MINIMUM_SPEED = 1.0

class ShipRepository(
    private val shipDao: ShipLocationDao, private val apiService: DigitrafficApiService
) {
    /**
     * Generate time range strings for API calls
     * @return Pair of (fromTime, toTime) formatted for API
     */
    private fun getTwoDaysTimeRange(): Pair<String, String> {
        val now = now()
        val fromTime = now.minusSeconds(24 * 60 * 60) // -24 hours
        val toTime = now.plusSeconds(24 * 60 * 60)   // +24 hours

        val formatter = DateTimeFormatter.ISO_INSTANT
        return Pair(
            formatter.format(fromTime), formatter.format(toTime)
        )
    }

    private fun getHalfHourTimeRange(): Pair<Long, Long> {
        val now = now()
        val fromTime = now.minusSeconds(30 * 60) // -30 minutes
        val toTime = now

        return Pair(fromTime.toEpochMilli(), toTime.toEpochMilli())
    }

    /**
     * Fetch port calls using both ETA and ETD queries
     */
    private suspend fun fetchAllPortCalls(portId: String): List<ApiPortCall> {
        val (fromTime, toTime) = getTwoDaysTimeRange()

        try {
            // Make both API calls
            val etaResponse = apiService.getPortCallsByEta(portId, fromTime, toTime)
            val etdResponse = apiService.getPortCallsByEtd(portId, fromTime, toTime)

            val etaPortCalls = if (etaResponse.isSuccessful) {
                etaResponse.body()?.portCalls ?: emptyList()
            } else {
                Log.w(
                    "ShipRepository",
                    "Failed to fetch ETA port calls for $portId: ${etaResponse.code()}"
                )
                emptyList()
            }

            val etdPortCalls = if (etdResponse.isSuccessful) {
                etdResponse.body()?.portCalls ?: emptyList()
            } else {
                Log.w(
                    "ShipRepository",
                    "Failed to fetch ETD port calls for $portId: ${etdResponse.code()}"
                )
                emptyList()
            }

            // Combine and deduplicate port calls by some unique identifier
            val allPortCalls = (etaPortCalls + etdPortCalls).distinctBy {
                "${it.mmsi}-${it.portCallId}"
            }

            Log.d(
                "ShipRepository",
                "Fetched ${etaPortCalls.size} ETA calls, ${etdPortCalls.size} ETD calls, ${allPortCalls.size} total unique calls for $portId"
            )
            return allPortCalls

        } catch (e: Exception) {
            Log.e("ShipRepository", "Error fetching port calls for $portId", e)
            return emptyList()
        }
    }

    suspend fun refreshShipLocation(mmsi: String): Result<List<ShipLocation>> =
        withContext(Dispatchers.IO) {
            return@withContext try {
                val now = now()
                val fromTime = now.minusSeconds(30 * 60) // -30 minutes
                val formatter = DateTimeFormatter.ISO_INSTANT
                val fromString = formatter.format(fromTime)

                Log.d(
                    "ShipRepository",
                    "Starting to fetch ship locations for MMSI: $mmsi since $fromString"
                )
                val response = apiService.getShipLocation(mmsi, fromTime.toEpochMilli())

                Log.d(
                    "ShipRepository",
                    "Ship locations API response received - code: ${response.code()}, successful: ${response.isSuccessful}"
                )

                if (response.isSuccessful) {
                    val shipFeatures = response.body()?.features ?: emptyList()
                    Log.d(
                        "ShipRepository",
                        "Successfully parsed ${shipFeatures.size} ship locations from API response"
                    )

                    val ships = shipFeatures.filter { ship ->
                        (ship.properties.sog ?: 0.0) >= MINIMUM_SPEED
                    }
                        .map { feature ->
                            ShipLocation(
                                mmsi = feature.properties.mmsi,
                                name = "", // Ship name might not be available in location data
                                latitude = feature.geometry.coordinates[1],
                                longitude = feature.geometry.coordinates[0],
                                lastUpdated = Date(
                                    feature.properties.timestampExternal ?: now.toEpochMilli()
                                )
                            )
                        }

                    if (ships.isNotEmpty()) {
                        shipDao.insertShipLocations(ships)
                        Log.d(
                            "ShipRepository",
                            "Successfully inserted ${ships.size} ship locations into database"
                        )
                    }

                    Result.success(ships)
                } else {
                    val errorMsg =
                        "Failed to fetch ship locations: HTTP ${response.code()} - ${response.message()}"
                    Log.e("ShipRepository", errorMsg)

                    val errorBody = response.errorBody()?.string()
                    if (!errorBody.isNullOrEmpty()) {
                        Log.e(
                            "ShipRepository", "Error response body for ship locations: $errorBody"
                        )
                    }

                    Result.failure(Exception(errorMsg))
                }
            } catch (e: Exception) {
                Log.e(
                    "ShipRepository",
                    "Exception occurred while fetching ship locations: ${e.message}",
                    e
                )
                Result.failure(e)
            }
        }

    suspend fun refreshShipLocationsByArea(
        latitude: Double, longitude: Double, radiusKm: Double
    ): Result<List<ShipLocation>> = withContext(Dispatchers.IO) {
        return@withContext try {
            Log.d(
                "ShipRepository",
                "Starting to fetch ship locations by area - lat: $latitude, lon: $longitude, radius: ${radiusKm}km"
            )
            val (fromTime, toTime) = getHalfHourTimeRange()
            val response =
                apiService.getShipLocationsByArea(latitude, longitude, radiusKm, fromTime, toTime)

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

                val ships =
                    shipFeatures.filter { ship -> (ship.properties.sog ?: 0.0) >= MINIMUM_SPEED }
                        .map { feature ->
                            ShipLocation(
                                mmsi = feature.properties.mmsi,
                                name = "",
                                latitude = feature.geometry.coordinates[1],
                                longitude = feature.geometry.coordinates[0],
                                lastUpdated = Date(
                                    feature.properties.timestampExternal ?: now().toEpochMilli()
                                )
                            )
                        }

                if (ships.isNotEmpty()) {
                    shipDao.insertShipLocations(ships)
                    Log.d(
                        "ShipRepository",
                        "Successfully inserted ${ships.size} ship locations by area into database"
                    )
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
}
