package fi.pp.tee.laivahalytin.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.BlockedShip
import fi.pp.tee.laivahalytin.data.model.NearbyShip
import fi.pp.tee.laivahalytin.data.model.NearbyShipItem
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.repository.LocationRepository
import fi.pp.tee.laivahalytin.data.repository.ShipRepository
import fi.pp.tee.laivahalytin.util.PortCallUtils
import kotlinx.coroutines.launch

class NearbyViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LaivahalytinApplication
    private val database = app.database
    private val nearbyShipDao = database.nearbyShipDao()
    private val appSettingsDao = database.appSettingsDao()
    private val portCallDao = database.portCallDao()
    private val blockedShipDao = database.blockedShipDao()

    private val shipRepository = ShipRepository(nearbyShipDao, app.apiService, portCallDao, appSettingsDao)
    private val locationRepository = LocationRepository(application, appSettingsDao, nearbyShipDao, shipRepository)

    private val _nearbyShips = MediatorLiveData<List<NearbyShipItem>>()
    val nearbyShips: LiveData<List<NearbyShipItem>> = _nearbyShips

    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private val _selectedShipMmsi = MutableLiveData<Long?>()
    val selectedShipMmsi: LiveData<Long?> = _selectedShipMmsi

    init {
        setupLiveDataObservation()
        loadSelectedShipMmsi()
    }

    private fun setupLiveDataObservation() {
        // Observe nearby ships from database and transform them to display items
        _nearbyShips.addSource(nearbyShipDao.getAllNearbyShips()) { combineSources() }
        _nearbyShips.addSource(blockedShipDao.getAllBlockedShips()) { combineSources() }
        
        // Observe AppSettings to detect when ship location is disabled or selected ship changes
        _nearbyShips.addSource(appSettingsDao.getAppSettingsLive()) { settings ->
            _selectedShipMmsi.value = settings?.selectedShipMmsi
            combineSources()
        }
    }

    private fun combineSources() {
        viewModelScope.launch {
            try {
                val nearbyShips = nearbyShipDao.getAllNearbyShipsList()
                val blockedShips = blockedShipDao.getAllBlockedShipsList()
                val blockedMmsiSet = blockedShips.map { it.mmsi }.toSet()

                if (nearbyShips.isEmpty()) {
                    _nearbyShips.value = emptyList()
                    return@launch
                }

                // Get current location (GPS or ship-based depending on settings)
                // This uses the centralized logic from LocationRepository
                val currentLocation = locationRepository.getCurrentLocationForAlerts()
                if (currentLocation == null) {
                    _errorMessage.value = "Sijaintia ei voitu määrittää"
                    _nearbyShips.value = emptyList()
                    return@launch
                }

                val referenceLocation = currentLocation

                Log.d(
                    "NearbyViewModel", "Processing ${nearbyShips.size} nearby ships from database"
                )

                // Convert to NearbyShipItem and calculate current distances
                val nearbyShipItems = nearbyShips.map { ship ->
                    val distance = calculateDistance(
                        referenceLocation.first, referenceLocation.second,
                        ship.latitude, ship.longitude
                    )

                    // Get the nearest port call for this ship (single DB query)
                    val nearestPortCall =
                        PortCallUtils.findNearestPortCallToCurrentTime(ship.mmsi, portCallDao)

                    // Try to get a better ship name if current name is empty
                    val displayName = when {
                        ship.name.isNotBlank() -> ship.name
                        else -> {
                            // Use ship name from the nearest port call if available
                            val portCallName = nearestPortCall?.shipName?.takeIf { it.isNotBlank() }
                            if (portCallName != null) {
                                // Update the ship in database with the found name
                                updateShipNameInDatabase(ship, portCallName)
                                portCallName
                            } else {
                                "Alus ${ship.mmsi}"
                            }
                        }
                    }

                    // Get port call information using the already found nearest port call
                    val portCallInfo = getShipPortCallInfo(nearestPortCall)

                    // Try to map destination to a port name
                    val destination = ship.destination?.let {
                        val portDao = database.portDao()
                        val port = portDao.getPort(it)
                        port?.name ?: it
                    }


                    NearbyShipItem(
                        mmsi = ship.mmsi,
                        name = displayName,
                        distance = distance,
                        latitude = ship.latitude,
                        longitude = ship.longitude,
                        lastUpdated = ship.lastUpdated,
                        isBlocked = blockedMmsiSet.contains(ship.mmsi),
                        portCallId = portCallInfo?.portCallId,
                        currentPortName = portCallInfo?.currentPortName,
                        currentPortCountry = portCallInfo?.currentPortCountry,
                        eventType = portCallInfo?.eventType,
                        prevPortName = portCallInfo?.prevPortName,
                        prevPortCountry = portCallInfo?.prevPortCountry,
                        nextPortName = portCallInfo?.nextPortName,
                        nextPortCountry = portCallInfo?.nextPortCountry,
                        destination = destination
                    )
                }.sortedBy { it.distance }

                Log.d("NearbyViewModel", "Displaying ${nearbyShipItems.size} nearby ships")
                _nearbyShips.value = nearbyShipItems

            } catch (e: Exception) {
                Log.e("NearbyViewModel", "Exception in combineSources", e)
                _errorMessage.value = "Odottamaton virhe: ${e.message}"
                _nearbyShips.value = emptyList()
            }
        }
    }

    fun refreshNearbyShips() {
        refreshFromApi()
    }

    private fun refreshFromApi() {
        viewModelScope.launch {
            try {
                _isLoading.value = true
                _errorMessage.value = null

                // Get app settings to check radius
                val settings = appSettingsDao.getAppSettings()
                val radiusKm = settings?.alertDistanceKm ?: 10.0

                // Get current location (GPS or ship-based depending on settings)
                // This uses the centralized logic from LocationRepository
                val currentLocation = locationRepository.getCurrentLocationForAlerts()
                if (currentLocation == null) {
                    _errorMessage.value = "Sijaintia ei voitu määrittää"
                    _isLoading.value = false
                    return@launch
                }

                val referenceLocation = currentLocation

                Log.d(
                    "NearbyViewModel",
                    "Refreshing from API - Reference location: ${referenceLocation.first}, ${referenceLocation.second}"
                )

                Log.d("NearbyViewModel", "Using radius for API refresh: ${radiusKm}km")

                // Fetch fresh ships within radius from API
                val result = shipRepository.refreshShipLocationsByArea(
                    referenceLocation.first, referenceLocation.second, radiusKm
                )

                if (result.isSuccess) {
                    Log.d("NearbyViewModel", "Successfully refreshed ship data from API")
                    // The LiveData observer will automatically update the UI when database changes
                } else {
                    val error = result.exceptionOrNull()
                    Log.e("NearbyViewModel", "Failed to refresh nearby ships from API", error)
                    _errorMessage.value = "Virhe päivittäessä lähistön laivoja: ${error?.message}"
                }

            } catch (e: Exception) {
                Log.e("NearbyViewModel", "Exception in refreshFromApi", e)
                _errorMessage.value = "Odottamaton virhe päivittäessä: ${e.message}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun toggleShipBlock(mmsi: Long, isBlocked: Boolean) {
        viewModelScope.launch {
            try {
                if (isBlocked) {
                    // Block the ship
                    val shipName = nearbyShipDao.getNearbyShip(mmsi)?.name ?: "Alus $mmsi"
                    val blockedShip = BlockedShip(
                        mmsi = mmsi, shipName = shipName, blockedAt = java.util.Date()
                    )
                    blockedShipDao.insertBlockedShip(blockedShip)
                    Log.d("NearbyViewModel", "Blocked ship: $mmsi")
                } else {
                    // Unblock the ship
                    blockedShipDao.removeBlockedShip(mmsi)
                    Log.d("NearbyViewModel", "Unblocked ship: $mmsi")
                }
            } catch (e: Exception) {
                Log.e("NearbyViewModel", "Error toggling ship block for MMSI $mmsi", e)
                _errorMessage.value = "Virhe laivan estossa: ${e.message}"
            }
        }
    }

    private suspend fun getShipPortCallInfo(portCall: PortCall?): ShipPortCallInfo? {
        return try {
            if (portCall != null) {
                // Get port information
                val portDao = database.portDao()
                val currentPort = portDao.getPort(portCall.portId)
                val prevPort = portCall.prevPort?.let { portDao.getPort(it) }
                val nextPort = portCall.nextPort?.let { portDao.getPort(it) }

                ShipPortCallInfo(
                    portCallId = portCall.id,
                    currentPortName = currentPort?.name,
                    currentPortCountry = currentPort?.country,
                    eventType = portCall.eventType,
                    prevPortName = prevPort?.name,
                    prevPortCountry = prevPort?.country,
                    nextPortName = nextPort?.name,
                    nextPortCountry = nextPort?.country
                )
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w("NearbyViewModel", "Error getting port call info", e)
            null
        }
    }

    // Data class to hold port call info for a ship
    private data class ShipPortCallInfo(
        val portCallId: String,
        val currentPortName: String?,
        val currentPortCountry: String?,
        val eventType: String,
        val prevPortName: String?,
        val prevPortCountry: String?,
        val nextPortName: String?,
        val nextPortCountry: String?
    )

    private suspend fun updateShipNameInDatabase(ship: NearbyShip, newName: String) {
        try {
            val updatedShip = ship.copy(name = newName)
            nearbyShipDao.updateNearbyShip(updatedShip)
            Log.d("NearbyViewModel", "Updated ship name for MMSI ${ship.mmsi} to '$newName'")
        } catch (e: Exception) {
            Log.w("NearbyViewModel", "Error updating ship name for MMSI ${ship.mmsi}", e)
        }
    }

    /**
     * Select a ship to use as the current location for distance-based alerts
     * Automatically enables the useShipAsLocation feature
     */
    fun selectShipAsLocation(ship: NearbyShipItem) {
        viewModelScope.launch {
            try {
                appSettingsDao.setSelectedShipMmsi(ship.mmsi)
                appSettingsDao.setUseShipAsLocation(true)
                _selectedShipMmsi.value = ship.mmsi
                Log.d("NearbyViewModel", "Selected ship ${ship.mmsi} (${ship.name}) as location and enabled feature")
                // UI will update automatically when combineSources is triggered
            } catch (e: Exception) {
                Log.e("NearbyViewModel", "Error selecting ship as location", e)
                _errorMessage.value = "Virhe laivan valinnassa: ${e.message}"
            }
        }
    }

    /**
     * Clear the selected ship (revert to GPS location)
     */
    fun clearSelectedShip() {
        viewModelScope.launch {
            try {
                appSettingsDao.setSelectedShipMmsi(null)
                _selectedShipMmsi.value = null
                Log.d("NearbyViewModel", "Cleared selected ship, reverting to GPS location")
            } catch (e: Exception) {
                Log.e("NearbyViewModel", "Error clearing selected ship", e)
                _errorMessage.value = "Virhe laivan valinnan poistamisessa: ${e.message}"
            }
        }
    }

    /**
     * Load the selected ship MMSI from database on ViewModel initialization
     */
    private fun loadSelectedShipMmsi() {
        viewModelScope.launch {
            try {
                val settings = appSettingsDao.getAppSettings()
                _selectedShipMmsi.value = settings?.selectedShipMmsi
                Log.d("NearbyViewModel", "Loaded selected ship MMSI: ${settings?.selectedShipMmsi}")
            } catch (e: Exception) {
                Log.w("NearbyViewModel", "Error loading selected ship MMSI", e)
            }
        }
    }

    /**
     * Calculate distance between two coordinates using Haversine formula
     * @return Distance in kilometers
     */
    private fun calculateDistance(
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ): Double {
        val earthRadiusKm = 6371.0

        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)

        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
                kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
                kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)

        val c = 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))

        return earthRadiusKm * c
    }
}
