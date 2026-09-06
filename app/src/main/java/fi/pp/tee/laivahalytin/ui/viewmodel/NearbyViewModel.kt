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
import fi.pp.tee.laivahalytin.util.GeoUtils
import fi.pp.tee.laivahalytin.util.PortCallUtils
import fi.pp.tee.laivahalytin.util.ShipMatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class NearbyViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LaivahalytinApplication
    private val database = app.database
    private val nearbyShipDao = database.nearbyShipDao()
    private val appSettingsDao = database.appSettingsDao()
    private val portCallDao = database.portCallDao()
    private val blockedShipDao = database.blockedShipDao()

    private val shipRepository = app.shipRepository
    private val locationRepository =
        LocationRepository(application, appSettingsDao, nearbyShipDao, shipRepository)

    private val _nearbyShips = MediatorLiveData<List<NearbyShipItem>>()
    val nearbyShips: LiveData<List<NearbyShipItem>> = _nearbyShips

    private val _isRefreshing = MutableLiveData<Boolean>()
    val isRefreshing: LiveData<Boolean> = _isRefreshing

    // True while the display path is resolving a location fix and there is nothing to show
    // yet. Drives a loading indicator so a cold/slow GPS fix isn't a bare empty tab.
    private val _isLocating = MutableLiveData<Boolean>()
    val isLocating: LiveData<Boolean> = _isLocating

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

    private var combineJob: Job? = null

    private fun combineSources() {
        // Cancel any in-flight pass so the most recent trigger wins. Each DB change
        // (ships, blocks, settings) re-runs this; without cancellation a slow pass — e.g.
        // one awaiting a GPS fix — can finish last and overwrite the list with the stale
        // snapshot it read, so the tab "ignores" a refresh that completed in the meantime.
        combineJob?.cancel()
        combineJob = viewModelScope.launch {
            try {
                val nearbyShips = nearbyShipDao.getAllNearbyShipsList()
                val blockedShips = blockedShipDao.getAllBlockedShipsList()
                val blockedMmsiSet = blockedShips.map { it.mmsi }.filter { it > 0 }.toSet()
                val blockedImoSet = blockedShips.mapNotNull { it.imo }.filter { it > 0 }.toSet()

                if (nearbyShips.isEmpty()) {
                    _nearbyShips.value = emptyList()
                    return@launch
                }

                // Get current location (GPS or ship-based depending on settings)
                // This uses the centralized logic from LocationRepository.
                // Show a locating indicator only on first/empty load, so routine re-renders
                // (e.g. after blocking a ship) don't flash the spinner while the list is up.
                val showLocating = _nearbyShips.value.isNullOrEmpty()
                if (showLocating) _isLocating.value = true
                val currentLocation = try {
                    locationRepository.getCurrentLocation(background = false)
                } finally {
                    if (showLocating) _isLocating.value = false
                }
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
                    val distance = GeoUtils.calculateDistance(
                        referenceLocation.first, referenceLocation.second,
                        ship.latitude, ship.longitude
                    )

                    // Get the nearest port call for this ship (single DB query)
                    val nearestPortCall =
                        PortCallUtils.findNearestPortCallToCurrentTime(ship.mmsi, ship.imo ?: 0L, portCallDao)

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
                        imo = ship.imo ?: 0L,
                        name = displayName,
                        distance = distance,
                        latitude = ship.latitude,
                        longitude = ship.longitude,
                        lastUpdated = ship.lastUpdated,
                        isBlocked = ShipMatching.isBlocked(
                            ship.mmsi, ship.imo ?: 0L, blockedMmsiSet, blockedImoSet
                        ),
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

            } catch (e: CancellationException) {
                // A newer pass superseded this one — leave its (in-progress) result alone.
                throw e
            } catch (e: Exception) {
                Log.e("NearbyViewModel", "Exception in combineSources", e)
                _errorMessage.value = "Odottamaton virhe: ${e.message}"
                _nearbyShips.value = emptyList()
            }
        }
    }

    fun refreshNearbyShips(force: Boolean = false) {
        refreshFromApi(force)
    }

    private fun refreshFromApi(force: Boolean) {
        viewModelScope.launch {
            // Cheap throttle check first — avoid slow GPS work if cache is still fresh.
            // Forced refreshes (fab tap, snackbar retry) bypass the throttle entirely.
            if (!force && !shipRepository.shouldRefreshNearbyShips()) {
                Log.d("NearbyViewModel", "Nearby-ships refresh skipped — within throttle window")
                return@launch
            }

            _isRefreshing.value = true
            try {
                _errorMessage.value = null

                // Get app settings to check radius
                val settings = appSettingsDao.getAppSettings()
                val radiusKm = settings?.alertDistanceKm ?: 10.0

                Log.d("NearbyViewModel", "Resolving current location (GPS or selected ship)")

                // Get current location with fresh API fetch for ship-based location
                val currentLocation = locationRepository.getCurrentLocation(background = false)
                if (currentLocation == null) {
                    _errorMessage.value = "Sijaintia ei voitu määrittää"
                    return@launch
                }

                val referenceLocation = currentLocation

                Log.d(
                    "NearbyViewModel",
                    "Requesting nearby-ships refresh — location: ${referenceLocation.first}, ${referenceLocation.second}, radius: ${radiusKm}km"
                )

                val result = shipRepository.refreshNearbyShips(
                    referenceLocation.first, referenceLocation.second, radiusKm, force = force
                )

                if (result.isFailure) {
                    val error = result.exceptionOrNull()
                    Log.e("NearbyViewModel", "Nearby-ships refresh failed", error)
                    _errorMessage.value = "Virhe päivittäessä lähistön laivoja: ${error?.message}"
                }

            } catch (e: Exception) {
                Log.e("NearbyViewModel", "Exception in refreshFromApi", e)
                _errorMessage.value = "Odottamaton virhe päivittäessä: ${e.message}"
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun toggleShipBlock(mmsi: Long, imo: Long, isBlocked: Boolean) {
        viewModelScope.launch {
            try {
                if (isBlocked) {
                    // Block the ship
                    val shipName = nearbyShipDao.getNearbyShip(mmsi)?.name ?: "Alus $mmsi"
                    val blockedShip = BlockedShip(
                        mmsi = mmsi,
                        shipName = shipName,
                        blockedAt = java.util.Date(),
                        imo = imo.takeIf { it > 0 }
                    )
                    // Surrogate-id table no longer dedups by MMSI on insert; clear any
                    // existing block for the same identity first to avoid duplicates.
                    blockedShipDao.removeBlockedShipByMmsiOrImo(mmsi, imo)
                    blockedShipDao.insertBlockedShip(blockedShip)
                    Log.d("NearbyViewModel", "Blocked ship: mmsi=$mmsi imo=$imo")
                } else {
                    // Unblock the ship by MMSI or IMO, since it may have been blocked
                    // under a different MMSI namespace (e.g. a stale port-call MMSI).
                    blockedShipDao.removeBlockedShipByMmsiOrImo(mmsi, imo)
                    Log.d("NearbyViewModel", "Unblocked ship: mmsi=$mmsi imo=$imo")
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
                Log.d(
                    "NearbyViewModel",
                    "Selected ship ${ship.mmsi} (${ship.name}) as location and enabled feature"
                )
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

}
