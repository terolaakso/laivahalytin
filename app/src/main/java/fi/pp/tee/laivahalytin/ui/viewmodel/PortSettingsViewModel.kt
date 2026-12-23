package fi.pp.tee.laivahalytin.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.PortSettings
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    private var currentPortId: String = ""

    fun loadPortSettings(portId: String) {
        currentPortId = portId
        viewModelScope.launch {
            try {
                _isLoading.value = true
                val settings = portSettingsDao.getPortSettings(portId)
                _currentSettings.value = settings ?: PortSettings(portId = portId)
                _isMonitoring.value = settings != null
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
                portRepository.updatePortSelection(currentPortId, true)
                val current = _currentSettings.value ?: PortSettings(portId = currentPortId)
                _currentSettings.value = current
                portSettingsDao.insertPortSettings(current)
                _isMonitoring.value = true
                app.refreshPortCallsForPort(currentPortId)
            } else {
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

    /** Both offsets are in minutes; a negative departure offset means before departure. */
    fun updateTimeOffsets(arrivalMinutes: Int, departureMinutes: Int) {
        val current = _currentSettings.value ?: return
        val updated = current.copy(
            arrivalTimeOffsetHours = arrivalMinutes / 60,
            arrivalTimeOffsetMinutes = arrivalMinutes % 60,
            departureTimeOffsetHours = departureMinutes / 60,
            departureTimeOffsetMinutes = departureMinutes % 60
        )
        if (updated != current) {
            _currentSettings.value = updated
            savePortSettings(updated)
        }
    }

    private fun savePortSettings(settings: PortSettings) {
        viewModelScope.launch {
            // The last save is typically made while the screen is closing, which clears this
            // ViewModel; it must still reach the database.
            withContext(NonCancellable) {
                try {
                    portSettingsDao.insertPortSettings(settings)
                } catch (e: Exception) {
                    Log.e("PortSettingsViewModel", "Error saving settings", e)
                }
            }
        }
    }
}
