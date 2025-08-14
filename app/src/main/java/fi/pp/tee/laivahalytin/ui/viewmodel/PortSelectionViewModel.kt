package fi.pp.tee.laivahalytin.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.switchMap
import androidx.lifecycle.viewModelScope
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.Port
import kotlinx.coroutines.launch

class PortSelectionViewModel(application: Application) : AndroidViewModel(application) {
    
    private val app = application as LaivahalytinApplication
    private val portRepository = app.portRepository
    private val database = app.database
    private val portSettingsDao = database.portSettingsDao()
    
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
    
    init {
        // Sync port selections with existing settings on startup
        syncPortSelectionsWithSettings()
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
                .onSuccess {
                    // After refreshing ports, sync selections with settings
                    syncPortSelectionsWithSettings()
                }
                .onFailure { exception ->
                    _errorMessage.value = exception.message
                }
            
            _isLoading.value = false
        }
    }
    
    fun togglePortSelection(port: Port) {
        viewModelScope.launch {
            if (port.isSelected) {
                // If unchecking, disable all alerts for this port
                val settings = portSettingsDao.getPortSettings(port.portId)
                if (settings != null) {
                    val updatedSettings = settings.copy(
                        arrivalAlertEnabled = false,
                        departureAlertEnabled = false
                    )
                    portSettingsDao.insertPortSettings(updatedSettings)
                }
                portRepository.updatePortSelection(port.portId, false)
            } else {
                // If checking, just mark as selected (user can configure alerts later)
                portRepository.updatePortSelection(port.portId, true)
                
                // Check if there are existing alert settings, and if so, trigger immediate alert check
                val existingSettings = portSettingsDao.getPortSettings(port.portId)
                if (existingSettings != null && (existingSettings.arrivalAlertEnabled || existingSettings.departureAlertEnabled)) {
                    app.checkPortAlertsImmediately(port.portId)
                }
            }
        }
    }
    
    fun clearError() {
        _errorMessage.value = null
    }
    
    private fun syncPortSelectionsWithSettings() {
        viewModelScope.launch {
            try {
                // Get all existing port settings
                val allSettings = portSettingsDao.getAllPortSettings()
                
                // Mark ports as selected only if they have enabled alerts
                allSettings.forEach { settings ->
                    val hasEnabledAlerts = settings.arrivalAlertEnabled || settings.departureAlertEnabled
                    portRepository.updatePortSelection(settings.portId, hasEnabledAlerts)
                }
            } catch (e: Exception) {
                // Silently handle any sync errors
            }
        }
    }
}
