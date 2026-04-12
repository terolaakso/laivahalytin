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
    private val portCallDao = database.portCallDao()
    private val alertHistoryDao = database.alertHistoryDao()
    private val portRepository = app.portRepository

    private val _currentSettings = MutableLiveData<PortSettings>()
    val currentSettings: LiveData<PortSettings> = _currentSettings

    private val _isMonitoring = MutableLiveData<Boolean>()
    val isMonitoring: LiveData<Boolean> = _isMonitoring

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    // Debounce job for saving settings
    private var saveJob: Job? = null

    private var currentPortId: String = ""

    fun loadPortSettings(portId: String) {
        currentPortId = portId
        viewModelScope.launch {
            try {
                _isLoading.value = true
                val settings = portSettingsDao.getPortSettings(portId)
                _currentSettings.value = settings ?: PortSettings(portId = portId)
                // Port is monitored only if settings exist in DB with alerts enabled
                _isMonitoring.value = settings != null &&
                        (settings.arrivalAlertEnabled || settings.departureAlertEnabled)
                _isLoading.value = false
            } catch (e: Exception) {
                Log.e("PortSettingsViewModel", "Error loading settings", e)
                _isLoading.value = false
            }
        }
    }

    fun toggleMonitoring(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                // Enable monitoring: set Port.isSelected, create/update PortSettings with alerts enabled
                portRepository.updatePortSelection(currentPortId, true)
                val current = _currentSettings.value
                if (current != null) {
                    val updated = current.copy(
                        arrivalAlertEnabled = true,
                        departureAlertEnabled = true
                    )
                    _currentSettings.value = updated
                    portSettingsDao.insertPortSettings(updated)
                } else {
                    val newSettings = PortSettings(portId = currentPortId)
                    _currentSettings.value = newSettings
                    portSettingsDao.insertPortSettings(newSettings)
                }
                _isMonitoring.value = true
                app.checkPortAlertsImmediately(currentPortId)
            } else {
                // Disable monitoring: unset Port.isSelected, delete all port data
                portRepository.updatePortSelection(currentPortId, false)
                _currentSettings.value?.let { portSettingsDao.deletePortSettings(it) }
                portCallDao.deletePortCallsForPort(currentPortId)
                alertHistoryDao.deleteAlertsForPort(currentPortId)
                // Reset UI to defaults (not persisted)
                _currentSettings.value = PortSettings(portId = currentPortId)
                _isMonitoring.value = false
            }
        }
    }

    fun savePortSettings(settings: PortSettings) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(300)
            try {
                portSettingsDao.insertPortSettings(settings)
            } catch (e: Exception) {
                Log.e("PortSettingsViewModel", "Error saving settings", e)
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
