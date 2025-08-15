package fi.pp.tee.laivahalytin.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.AppSettings
import kotlinx.coroutines.launch

class AppSettingsViewModel(application: Application) : AndroidViewModel(application) {
    
    private val app = application as LaivahalytinApplication
    private val appSettingsDao = app.database.appSettingsDao()
    
    private val _currentSettings = MutableLiveData<AppSettings>()
    val currentSettings: LiveData<AppSettings> = _currentSettings
    
    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading
    
    init {
        loadAppSettings()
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
            } catch (e: Exception) {
                // If there's an error, use default settings
                _currentSettings.value = AppSettings()
            } finally {
                _isLoading.value = false
            }
        }
    }
    
    fun updateNotificationsEnabled(enabled: Boolean) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(notificationsEnabled = enabled)
            saveSettings(updated)
        }
    }
    
    fun updateBackgroundSyncEnabled(enabled: Boolean) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(backgroundSyncEnabled = enabled)
            saveSettings(updated)
        }
    }
    
    fun updateSyncInterval(minutes: Int) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(syncIntervalMinutes = minutes)
            saveSettings(updated)
        }
    }
    
    fun updateAlertDistance(distanceKm: Double) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(alertDistanceKm = distanceKm)
            saveSettings(updated)
        }
    }
    
    private fun saveSettings(settings: AppSettings) {
        viewModelScope.launch {
            try {
                appSettingsDao.updateAppSettings(settings)
                _currentSettings.value = settings
            } catch (e: Exception) {
                // Handle error silently or log it
            }
        }
    }
}
