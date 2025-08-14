package fi.pp.tee.laivahalytin.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.PortSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PortSettingsViewModel(application: Application) : AndroidViewModel(application) {
    
    private val app = application as LaivahalytinApplication
    private val database = app.database
    private val portSettingsDao = database.portSettingsDao()
    private val portDao = database.portDao()
    
    private val _currentSettings = MutableLiveData<PortSettings>()
    val currentSettings: LiveData<PortSettings> = _currentSettings
    
    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading
    
    // Debounce job for saving settings
    private var saveJob: Job? = null
    
    fun loadPortSettings(portId: String) {
        Log.d("PortSettingsViewModel", "Loading settings for port: $portId")
        viewModelScope.launch {
            try {
                _isLoading.value = true
                
                val settings = portSettingsDao.getPortSettings(portId) ?: PortSettings(portId = portId)
                _currentSettings.value = settings
                
                // Update port selection based on whether any alerts are enabled
                val existingSettings = portSettingsDao.getPortSettings(portId)
                if (existingSettings != null) {
                    val hasEnabledAlerts = existingSettings.arrivalAlertEnabled || existingSettings.departureAlertEnabled
                    portDao.updatePortSelection(portId, hasEnabledAlerts)
                }
                
                _isLoading.value = false
                Log.d("PortSettingsViewModel", "Settings loaded successfully")
            } catch (e: Exception) {
                Log.e("PortSettingsViewModel", "Error loading settings", e)
                _isLoading.value = false
            }
        }
    }
    
    fun savePortSettings(settings: PortSettings) {
        // Cancel previous save job to debounce rapid updates
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(300) // Debounce for 300ms
            try {
                portSettingsDao.insertPortSettings(settings)
                // Update port selection based on whether any alerts are enabled
                val hasEnabledAlerts = settings.arrivalAlertEnabled || settings.departureAlertEnabled
                portDao.updatePortSelection(settings.portId, hasEnabledAlerts)
                
                // If alerts are enabled, check for alerts immediately
                if (hasEnabledAlerts) {
                    app.checkPortAlertsImmediately(settings.portId)
                }
            } catch (e: Exception) {
                Log.e("PortSettingsViewModel", "Error saving settings", e)
            }
        }
    }
    
    fun updateArrivalAlertEnabled(enabled: Boolean) {
        _currentSettings.value?.let { current ->
            if (current.arrivalAlertEnabled != enabled) {
                val updated = current.copy(arrivalAlertEnabled = enabled)
                _currentSettings.value = updated
                savePortSettings(updated)
            }
        }
    }
    
    fun updateDepartureAlertEnabled(enabled: Boolean) {
        _currentSettings.value?.let { current ->
            if (current.departureAlertEnabled != enabled) {
                val updated = current.copy(departureAlertEnabled = enabled)
                _currentSettings.value = updated
                savePortSettings(updated)
            }
        }
    }
    
    fun updateArrivalTimeOffset(hours: Int, minutes: Int) {
        _currentSettings.value?.let { current ->
            if (current.arrivalTimeOffsetHours != hours || current.arrivalTimeOffsetMinutes != minutes) {
                val updated = current.copy(
                    arrivalTimeOffsetHours = hours,
                    arrivalTimeOffsetMinutes = minutes
                )
                _currentSettings.value = updated
                savePortSettings(updated)
            }
        }
    }
    
    fun updateDepartureTimeOffset(hours: Int, minutes: Int) {
        _currentSettings.value?.let { current ->
            if (current.departureTimeOffsetHours != hours || current.departureTimeOffsetMinutes != minutes) {
                val updated = current.copy(
                    departureTimeOffsetHours = hours,
                    departureTimeOffsetMinutes = minutes
                )
                _currentSettings.value = updated
                savePortSettings(updated)
            }
        }
    }
    
    override fun onCleared() {
        super.onCleared()
        saveJob?.cancel()
    }
}
