package fi.pp.tee.laivahalytin.data.repository

import android.util.Log
import androidx.lifecycle.LiveData
import fi.pp.tee.laivahalytin.data.database.PortCallDao
import fi.pp.tee.laivahalytin.data.database.PortDao
import fi.pp.tee.laivahalytin.data.model.Port
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.storage.FetchTimestamps
import fi.pp.tee.laivahalytin.network.DigitrafficApiService
import fi.pp.tee.laivahalytin.network.model.ApiPortCall
import fi.pp.tee.laivahalytin.network.model.SsnLocationFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.concurrent.TimeUnit

class PortRepository(
    private val portDao: PortDao,
    private val apiService: DigitrafficApiService,
    private val portCallDao: PortCallDao,
    private val fetchTimestamps: FetchTimestamps
) {

    private val refreshMutex = Mutex()
    private val _isFetchingPortCalls = MutableStateFlow(false)
    val isFetchingPortCalls: StateFlow<Boolean> = _isFetchingPortCalls.asStateFlow()

    fun getAllPorts(): LiveData<List<Port>> = portDao.getAllPorts()

    fun getPortsByCountry(country: String): LiveData<List<Port>> =
        portDao.getPortsByCountry(country)

    fun getDistinctCountries(): LiveData<List<String>> = portDao.getDistinctCountries()

    fun getSelectedPorts(): LiveData<List<Port>> = portDao.getSelectedPorts()

    suspend fun updatePortSelection(portId: String, isSelected: Boolean) {
        portDao.updatePortSelection(portId, isSelected)
    }

    suspend fun refreshPorts(): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            Log.d(TAG, "Starting to fetch ports from API")
            val response = apiService.getPorts()

            Log.d(
                TAG,
                "API response received - code: ${response.code()}, successful: ${response.isSuccessful}"
            )

            if (response.isSuccessful) {
                val responseBody = response.body()
                val apiPorts = responseBody?.ssnLocations?.features ?: emptyList()
                Log.d(TAG, "Successfully parsed ${apiPorts.size} ports from API response")

                // Get existing ports to preserve selection state
                val existingPorts = portDao.getAllPortsList()
                val existingPortsMap = existingPorts.associateBy { it.portId }

                val ports = apiPorts.map { feature ->
                    val existingPort = existingPortsMap[feature.properties.locode]
                    convertToPort(feature, existingPort?.isSelected ?: false)
                }
                portDao.insertPorts(ports)
                Log.d(TAG, "Successfully inserted ${ports.size} ports into database")
                Result.success(Unit)
            } else {
                val errorMsg =
                    "Failed to fetch ports: HTTP ${response.code()} - ${response.message()}"
                Log.e(TAG, errorMsg)

                val errorBody = response.errorBody()?.string()
                if (!errorBody.isNullOrEmpty()) {
                    Log.e(TAG, "Error response body: $errorBody")
                }

                Result.failure(Exception(errorMsg))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception occurred while fetching ports: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Throttled refresh of port calls for all selected ports. Respects a 30-minute gap between
     * fetches unless [force]=true (alarms pass force=true; user-triggered refreshes pass false).
     */
    suspend fun refreshPortCalls(force: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val now = System.currentTimeMillis()
            if (!shouldFetch(fetchTimestamps, force, now)) {
                val ageMs = now - fetchTimestamps.lastFetchMs(FetchTimestamps.KEY_PORT_CALLS)
                Log.d(
                    TAG,
                    "Skipping port-calls fetch — throttled (last fetch ${ageMs / 1000}s ago, force=$force)"
                )
                return@withLock Result.success(Unit)
            }
            _isFetchingPortCalls.value = true
            try {
                val portIds = portDao.getSelectedPortsList().map { it.portId }
                if (portIds.isNotEmpty()) fetchAndStorePortCalls(portIds)
                fetchTimestamps.setLastFetchMs(FetchTimestamps.KEY_PORT_CALLS, now)
                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Error in refreshPortCalls: ${e.message}", e)
                Result.failure(e)
            } finally {
                _isFetchingPortCalls.value = false
            }
        }
    }

    /**
     * Refresh port calls for a single newly-tracked port, bypassing the global throttle.
     * The throttle key tracks "last full refresh"; a freshly-selected port has no cached data
     * regardless, so it must fetch immediately. Does not advance the global timestamp.
     */
    suspend fun refreshPortCallsForPort(portId: String): Result<Unit> = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            if (portDao.getPort(portId)?.isSelected != true) {
                return@withLock Result.success(Unit)
            }
            _isFetchingPortCalls.value = true
            try {
                fetchAndStorePortCalls(listOf(portId))
                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Error in refreshPortCallsForPort($portId): ${e.message}", e)
                Result.failure(e)
            } finally {
                _isFetchingPortCalls.value = false
            }
        }
    }

    private suspend fun fetchAndStorePortCalls(portIds: List<String>) {
        val allPortCallEntities = mutableListOf<PortCall>()
        val processedPorts = mutableSetOf<String>()

        for (portId in portIds) {
            try {
                Log.d(TAG, "Processing port: $portId")
                val apiPortCalls = fetchAllPortCalls(portId)
                Log.d(TAG, "Fetched ${apiPortCalls.size} port calls for $portId")

                val portCallEntities = convertApiPortCallsToEntities(apiPortCalls, portId)
                allPortCallEntities.addAll(portCallEntities)
                processedPorts.add(portId)
            } catch (e: Exception) {
                Log.e(TAG, "Error processing port $portId: ${e.message}", e)
            }
        }

        if (allPortCallEntities.isNotEmpty()) {
            try {
                Log.d(
                    TAG,
                    "Performing batch database update for ${processedPorts.size} ports with ${allPortCallEntities.size} port calls"
                )
                for (portId in processedPorts) {
                    portCallDao.deletePortCallsForPort(portId)
                }
                portCallDao.insertPortCalls(allPortCallEntities)
                Log.d(TAG, "Completed batch database update")
            } catch (e: Exception) {
                Log.e(TAG, "Error in batch database update: ${e.message}", e)
            }
        }
    }

    private suspend fun fetchAllPortCalls(portId: String): List<ApiPortCall> {
        val (fromTime, toTime) = getTimeRange()

        try {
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

    private fun convertApiPortCallsToEntities(
        apiPortCalls: List<ApiPortCall>,
        portId: String
    ): List<PortCall> {
        val portCallEntities = mutableListOf<PortCall>()

        for (apiPortCall in apiPortCalls) {
            val portAreaDetails = apiPortCall.portAreaDetails ?: continue
            for (portAreaDetail in portAreaDetails) {
                val arrivalTime = portAreaDetail.eta?.let { parseDate(it) }
                    ?: portAreaDetail.ata?.let { parseDate(it) }
                val departureTime = portAreaDetail.etd?.let { parseDate(it) }
                    ?: portAreaDetail.atd?.let { parseDate(it) }

                if (arrivalTime != null) {
                    portCallEntities.add(
                        PortCall(
                            id = "${apiPortCall.portCallId}_${portAreaDetail.portAreaCode}_arrival",
                            portId = portId,
                            mmsi = apiPortCall.mmsi,
                            imoLloyds = apiPortCall.imoLloyds,
                            shipName = apiPortCall.vesselName,
                            eventType = "arrival",
                            estimatedTime = arrivalTime,
                            actualTime = portAreaDetail.ata?.let { parseDate(it) },
                            prevPort = apiPortCall.prevPort,
                            nextPort = apiPortCall.nextPort
                        )
                    )
                }

                if (departureTime != null) {
                    portCallEntities.add(
                        PortCall(
                            id = "${apiPortCall.portCallId}_${portAreaDetail.portAreaCode}_departure",
                            portId = portId,
                            mmsi = apiPortCall.mmsi,
                            imoLloyds = apiPortCall.imoLloyds,
                            shipName = apiPortCall.vesselName,
                            eventType = "departure",
                            estimatedTime = departureTime,
                            actualTime = portAreaDetail.atd?.let { parseDate(it) },
                            prevPort = apiPortCall.prevPort,
                            nextPort = apiPortCall.nextPort
                        )
                    )
                }
            }
        }

        return portCallEntities
    }

    private fun parseDate(dateString: String): Date? {
        return try {
            val instant = Instant.parse(dateString)
            Date.from(instant)
        } catch (_: Exception) {
            try {
                val zonedDateTime = ZonedDateTime.parse(dateString)
                Date.from(zonedDateTime.toInstant())
            } catch (e2: Exception) {
                Log.w(TAG, "Failed to parse date: $dateString", e2)
                null
            }
        }
    }

    private fun convertToPort(feature: SsnLocationFeature, isSelected: Boolean = false): Port {
        val coords = feature.geometry?.coordinates
        return Port(
            portId = feature.properties.locode,
            name = feature.properties.locationName,
            country = feature.properties.country,
            isSelected = isSelected,
            latitude = coords?.getOrNull(1),
            longitude = coords?.getOrNull(0)
        )
    }

    companion object {
        private const val TAG = "PortRepository"
        private val THROTTLE_MS = TimeUnit.MINUTES.toMillis(30)

        fun shouldFetch(ts: FetchTimestamps, force: Boolean, nowMs: Long): Boolean {
            if (force) return true
            val last = ts.lastFetchMs(FetchTimestamps.KEY_PORT_CALLS)
            return nowMs - last >= THROTTLE_MS
        }

        private fun getTimeRange(): Pair<String, String> {
            val now = Instant.now()
            val fromTime = now.minusSeconds(24 * 60 * 60)
            val toTime = now.plusSeconds(24 * 60 * 60)
            val formatter = DateTimeFormatter.ISO_INSTANT
            return Pair(formatter.format(fromTime), formatter.format(toTime))
        }
    }
}
