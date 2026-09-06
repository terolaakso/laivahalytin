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

    private val appSettingsLive = appSettingsDao.getAppSettingsLive()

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
        appSettingsLive.observeForever(appSettingsObserver)
    }

    private fun loadAppSettings() {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                var settings = appSettingsDao.getAppSettings()
                if (settings == null) {
                    settings = AppSettings()
                    appSettingsDao.insertAppSettings(settings)
                }
                _currentSettings.value = settings!!

                settings?.selectedShipMmsi?.let { mmsi ->
                    loadSelectedShip(mmsi)
                }
            } catch (e: Exception) {
                // Defaults keep the settings screen usable rather than leaving controls blank.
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
            _currentSettings.value = updated
            saveSettingsToDatabase(updated)

            val scheduler = AlarmManagerScheduler(getApplication())
            if (enabled) {
                scheduler.scheduleNextAlertCheck()
            } else {
                scheduler.cancelAlertChecks()
            }
        }
    }

    fun updateAlertDistance(distanceKm: Double) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(alertDistanceKm = distanceKm)
            // The controls read from _currentSettings, so publish before the async write to
            // keep typing responsive; the DB round-trip would otherwise fight the text watcher.
            _currentSettings.value = updated
            saveSettingsToDatabase(updated)
        }
    }

    fun setUseShipAsLocation(useShip: Boolean) {
        _currentSettings.value?.let { current ->
            // Leaving a selected MMSI behind when the mode is off would silently reinstate that
            // ship as the location the next time the switch is flipped on.
            val mmsi = if (useShip) current.selectedShipMmsi else null
            val updated = current.copy(useShipAsLocation = useShip, selectedShipMmsi = mmsi)
            _currentSettings.value = updated
            saveSettingsToDatabase(updated)

            if (!useShip) {
                _selectedShip.value = null
            }
        }
    }

    fun setSelectedShipMmsi(mmsi: Long?) {
        _currentSettings.value?.let { current ->
            val updated = current.copy(selectedShipMmsi = mmsi)
            _currentSettings.value = updated
            saveSettingsToDatabase(updated)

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
                // Swallowed: _currentSettings already shows the new value, and the LiveData
                // observer re-syncs the UI from the database on the next emission.
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Avoid leaks from observeForever
        appSettingsLive.removeObserver(appSettingsObserver)
    }
}
