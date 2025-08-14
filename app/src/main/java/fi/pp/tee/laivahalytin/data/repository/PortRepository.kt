package fi.pp.tee.laivahalytin.data.repository

import android.util.Log
import androidx.lifecycle.LiveData
import fi.pp.tee.laivahalytin.data.database.PortDao
import fi.pp.tee.laivahalytin.data.model.Port
import fi.pp.tee.laivahalytin.network.DigitrafficApiService
import fi.pp.tee.laivahalytin.network.model.SsnLocationFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PortRepository(
    private val portDao: PortDao,
    private val apiService: DigitrafficApiService
) {

    fun getAllPorts(): LiveData<List<Port>> = portDao.getAllPorts()

    fun getPortsByCountry(country: String): LiveData<List<Port>> =
        portDao.getPortsByCountry(country)

    fun getDistinctCountries(): LiveData<List<String>> = portDao.getDistinctCountries()

    fun getSelectedPorts(): LiveData<List<Port>> = portDao.getSelectedPorts()

    suspend fun getPort(portId: String): Port? = portDao.getPort(portId)

    suspend fun updatePortSelection(portId: String, isSelected: Boolean) {
        portDao.updatePortSelection(portId, isSelected)
    }

    suspend fun syncPortSelectionWithSettings() {
        // Get the PortSettingsDao through the database
        // Note: This is not ideal architecture, but it's the simplest fix for now
        (portDao as? androidx.room.RoomDatabase)
        // TODO: This would need the database reference or we need to inject PortSettingsDao
        // For now, let's implement this logic in the ViewModel initialization instead
    }

    suspend fun refreshPorts(): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            Log.d("PortRepository", "Starting to fetch ports from API")
            val response = apiService.getPorts()

            Log.d(
                "PortRepository",
                "API response received - code: ${response.code()}, successful: ${response.isSuccessful}"
            )

            if (response.isSuccessful) {
                val responseBody = response.body()
                val apiPorts = responseBody?.ssnLocations?.features ?: emptyList()
                Log.d(
                    "PortRepository",
                    "Successfully parsed ${apiPorts.size} ports from API response"
                )

                // Get existing ports to preserve selection state
                val existingPorts = portDao.getAllPortsList()
                val existingPortsMap = existingPorts.associateBy { it.portId }

                val ports = apiPorts.map { feature ->
                    val existingPort = existingPortsMap[feature.properties.locode]
                    convertToPort(feature, existingPort?.isSelected ?: false)
                }
                portDao.insertPorts(ports)
                Log.d("PortRepository", "Successfully inserted ${ports.size} ports into database")
                Result.success(Unit)
            } else {
                val errorMsg =
                    "Failed to fetch ports: HTTP ${response.code()} - ${response.message()}"
                Log.e("PortRepository", errorMsg)

                // Try to get error body for more details
                val errorBody = response.errorBody()?.string()
                if (!errorBody.isNullOrEmpty()) {
                    Log.e("PortRepository", "Error response body: $errorBody")
                }

                Result.failure(Exception(errorMsg))
            }
        } catch (e: Exception) {
            Log.e("PortRepository", "Exception occurred while fetching ports: ${e.message}", e)
            Result.failure(e)
        }
    }

    private fun convertToPort(feature: SsnLocationFeature, isSelected: Boolean = false): Port {
        val coordinates = feature.geometry?.coordinates

        val latitude = if (coordinates != null && coordinates.size >= 2) coordinates[1] else null
        val longitude = if (coordinates != null && coordinates.size >= 2) coordinates[0] else null

        return Port(
            portId = feature.properties.locode,
            name = feature.properties.locationName,
            country = feature.properties.country,
            latitude = latitude,
            longitude = longitude,
            isSelected = isSelected
        )
    }
}
