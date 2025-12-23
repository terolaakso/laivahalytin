package fi.pp.tee.laivahalytin.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.viewModelScope
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.AppSettings
import fi.pp.tee.laivahalytin.data.model.NearbyShip
import fi.pp.tee.laivahalytin.service.AlarmManagerScheduler
import kotlinx.coroutines.launch

class AppSettingsViewModel(application: Application) : AndroidViewModel(application) {
    
    private val app = application as LaivahalytinApplication
    private val appSettingsDao = app.database.appSettingsDao()
    private val nearbyShipDao = app.database.nearbyShipDao()
    
    private val _currentSettings = MutableLiveData<AppSettings?>()
    val currentSettings: LiveData<AppSettings?> = _currentSettings
    
    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading
    
    private val _selectedShip = MutableLiveData<NearbyShip?>()
    val selectedShip: LiveData<NearbyShip?> = _selectedShip
    
    private val appSettingsObserver = Observer<AppSettings?> { settings ->
        if (settings != null) {
            _currentSettings.value = settings
            val currentSelectedMmsi = _selectedShip.value?.mmsi
            if (settings.selectedShipMmsi != currentSelectedMmsi) {
                if (settings.selectedShipMmsi != null) {
                    loadSelectedShip(settings.selectedShipMmsi)
                } else {
                    _selectedShip.value = null
                }
            }
        }
    }
    
    init {
        loadAppSettings()
        // Observe settings changes from DB so UI reflects updates made elsewhere
        appSettingsDao.getAppSettingsLive().observeForever(appSettingsObserver)
    }
    
    private fun loadAppSettings() {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                var settings = appSettingsDao.getAppSettings()
                if (settings == null) {
                    // Create default settings if none exist
                    settings = AppSettings()
                    appSettingsDao.insertAppSettings(settings)
                }
                _currentSettings.value = settings!!
                
                // Load selected ship details if one is selected
                settings?.selectedShipMmsi?.let { mmsi ->
                    loadSelectedShip(mmsi)
                }
            } catch (e: Exception) {
                // If there's an error, use default settings
                _currentSettings.value = AppSettings()
            } finally {
                _isLoading.value = false
            }
        }
    }
    
    private fun loadSelectedShip(mmsi: Long) {
        viewModelScope.launch {
            try {
                val ship = nearbyShipDao.getNearbyShip(mmsi)
                _selectedShip.value = ship
            } catch (e: Exception) {
                _selectedShip.value = null
            }
        }
    }
    
    fun updateNotificationsEnabled(enabled: Boolean) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(notificationsEnabled = enabled)
            // Update UI state immediately
            _currentSettings.value = updated
            // Save to database asynchronously
            saveSettingsToDatabase(updated)
        }
    }
    
    fun updateBackgroundSyncEnabled(enabled: Boolean) {
        _currentSettings.value?.let { current ->
            var updated = current.copy(backgroundSyncEnabled = enabled)
            
            // If background sync is being disabled, also disable notifications
            if (!enabled && updated.notificationsEnabled) {
                updated = updated.copy(notificationsEnabled = false)
            }
            
            // Update UI state immediately
            _currentSettings.value = updated
            // Save to database asynchronously
            saveSettingsToDatabase(updated)
            
            // Handle alarm manager based on background sync setting
            val scheduler = AlarmManagerScheduler(getApplication())
            if (enabled) {
                // Start alarm manager when background sync is enabled
                scheduler.scheduleNextAlertCheck()
            } else {
                // Stop alarm manager when background sync is disabled
                scheduler.cancelAlertChecks()
            }
        }
    }
    
    fun updateSyncInterval(minutes: Int) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(syncIntervalMinutes = minutes)
            // Update UI state immediately
            _currentSettings.value = updated
            // Save to database asynchronously
            saveSettingsToDatabase(updated)
        }
    }
    
    fun updateAlertDistance(distanceKm: Double) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(alertDistanceKm = distanceKm)
            // Update UI state immediately
            _currentSettings.value = updated
            // Save to database asynchronously
            saveSettingsToDatabase(updated)
        }
    }
    
    fun setUseShipAsLocation(useShip: Boolean) {
        _currentSettings.value?.let { current ->
            // If disabling ship location, clear selected ship
            val mmsi = if (useShip) current.selectedShipMmsi else null
            val updated = current.copy(useShipAsLocation = useShip, selectedShipMmsi = mmsi)
            // Update UI state immediately
            _currentSettings.value = updated
            // Save to database asynchronously
            saveSettingsToDatabase(updated)
            
            // Clear selected ship if disabling
            if (!useShip) {
                _selectedShip.value = null
            }
        }
    }
    
    fun setSelectedShipMmsi(mmsi: Long?) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(selectedShipMmsi = mmsi)
            // Update UI state immediately
            _currentSettings.value = updated
            // Save to database asynchronously
            saveSettingsToDatabase(updated)
            
            // Load ship details
            if (mmsi != null) {
                loadSelectedShip(mmsi)
            } else {
                _selectedShip.value = null
            }
        }
    }
    
    fun clearSelectedShip() {
        setSelectedShipMmsi(null)
        setUseShipAsLocation(false)
    }
    
    private fun saveSettingsToDatabase(settings: AppSettings) {
        viewModelScope.launch {
            try {
                appSettingsDao.updateAppSettings(settings)
            } catch (e: Exception) {
                // Handle error silently or log it
                // If database save fails, we could revert _currentSettings.value here
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Avoid leaks from observeForever
        try {
            appSettingsDao.getAppSettingsLive().removeObserver(appSettingsObserver)
        } catch (_: Exception) {
        }
    }
}
