package fi.pp.tee.laivahalytin.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.switchMap
import androidx.lifecycle.viewModelScope
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.Port
import fi.pp.tee.laivahalytin.data.repository.LocationRepository
import fi.pp.tee.laivahalytin.data.repository.ShipRepository
import fi.pp.tee.laivahalytin.util.GeoUtils
import kotlinx.coroutines.launch

enum class PortSortMode {
    ALPHABETICAL,
    DISTANCE,
    ALERTS_FIRST
}

class PortSelectionViewModel(application: Application) : AndroidViewModel(application) {
    
    private val app = application as LaivahalytinApplication
    private val portRepository = app.portRepository
    private val database = app.database
    private val nearbyShipDao = database.nearbyShipDao()
    private val appSettingsDao = database.appSettingsDao()
    private val shipRepository = ShipRepository(nearbyShipDao, app.apiService, database.portCallDao(), appSettingsDao)
    private val locationRepository = LocationRepository(application, appSettingsDao, nearbyShipDao, shipRepository)

    private val _sortMode = MutableLiveData(PortSortMode.ALPHABETICAL)
    val sortMode: LiveData<PortSortMode> = _sortMode

    private val _isLocationAvailable = MutableLiveData(false)
    val isLocationAvailable: LiveData<Boolean> = _isLocationAvailable

    private val _sortedPorts = MutableLiveData<List<Port>>()
    val sortedPorts: LiveData<List<Port>> = _sortedPorts

    private val _selectedCountry = MutableLiveData<String>()
    val selectedCountry: LiveData<String> = _selectedCountry
    
    val availableCountries: LiveData<List<String>> = portRepository.getDistinctCountries()
    
    val ports: LiveData<List<Port>> = _selectedCountry.switchMap { country ->
        if (!country.isNullOrEmpty()) {
            portRepository.getPortsByCountry(country)
        } else {
            portRepository.getAllPorts()
        }
    }
    
    val selectedPorts: LiveData<List<Port>> = portRepository.getSelectedPorts()
    
    private val portsObserver = Observer<List<Port>> { portList ->
        applySortAndPost(portList)
    }

    init {
        ports.observeForever(portsObserver)
        checkLocationAvailability()
    }
    
    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading
    
    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage
    
    private var hasSetDefaultCountry = false
    
    init {
        refreshPorts()
    }
    
    fun selectCountry(country: String) {
        _selectedCountry.value = country
    }
    
    fun setDefaultCountryIfNeeded(countries: List<String>) {
        if (!hasSetDefaultCountry && countries.isNotEmpty()) {
            hasSetDefaultCountry = true
            if (countries.contains("Finland")) {
                _selectedCountry.value = "Finland"
            } else {
                // If Finland is not available, select the first country alphabetically
                _selectedCountry.value = countries.sorted().first()
            }
        }
    }
    
    fun refreshPorts() {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null

            portRepository.refreshPorts()
                .onFailure { exception ->
                    _errorMessage.value = exception.message
                }

            _isLoading.value = false
        }
    }
    
    fun clearError() {
        _errorMessage.value = null
    }
    
    fun setSortMode(mode: PortSortMode) {
        _sortMode.value = mode
        ports.value?.let { applySortAndPost(it) }
    }

    private fun applySortAndPost(ports: List<Port>) {
        viewModelScope.launch {
            val sorted = when (_sortMode.value) {
                PortSortMode.DISTANCE -> sortByDistance(ports)
                PortSortMode.ALERTS_FIRST -> sortByAlerts(ports)
                else -> ports
            }
            _sortedPorts.value = sorted
        }
    }

    private suspend fun sortByDistance(ports: List<Port>): List<Port> {
        val location = locationRepository.getCurrentLocation()
        if (location == null) {
            return ports
        }
        val (userLat, userLon) = location
        val (withCoords, withoutCoords) = ports.partition { it.latitude != null && it.longitude != null }
        val sortedWithCoords = withCoords.sortedBy { port ->
            GeoUtils.calculateDistance(userLat, userLon, port.latitude!!, port.longitude!!)
        }
        return sortedWithCoords + withoutCoords
    }

    private fun sortByAlerts(ports: List<Port>): List<Port> {
        return ports.sortedWith(compareByDescending<Port> { it.isSelected }.thenBy { it.name })
    }

    private fun checkLocationAvailability() {
        viewModelScope.launch {
            val location = locationRepository.getCurrentLocation()
            _isLocationAvailable.value = location != null
        }
    }

    override fun onCleared() {
        super.onCleared()
        ports.removeObserver(portsObserver)
    }
}
