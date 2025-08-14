package fi.pp.tee.laivahalytin.ui.fragment

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import fi.pp.tee.laivahalytin.data.model.PortSettings
import fi.pp.tee.laivahalytin.databinding.FragmentPortSettingsBinding
import fi.pp.tee.laivahalytin.ui.viewmodel.PortSettingsViewModel

class PortSettingsFragment : Fragment() {
    
    private var _binding: FragmentPortSettingsBinding? = null
    private val binding get() = _binding!!
    
    private val viewModel: PortSettingsViewModel by viewModels()
    
    // Store text watchers to prevent leaks
    private val textWatchers = mutableListOf<TextWatcher>()
    
    // Flag to prevent infinite loops when updating UI
    private var isUpdatingUI = false
    
    private val portId: String by lazy {
        arguments?.getString("portId") ?: ""
    }
    
    private val portName: String by lazy {
        arguments?.getString("portName") ?: ""
    }
    
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPortSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }
    
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        setupHeader()
        setupControls()
        observeViewModel()
        
        // Load settings for this port
        viewModel.loadPortSettings(portId)
    }
    
    private fun setupHeader() {
        binding.textViewPortName.text = portName
        binding.buttonBack.setOnClickListener {
            requireActivity().finish()
        }
    }
    
    private fun setupControls() {
        // Arrival alerts switch
        binding.switchArrivalAlerts.setOnCheckedChangeListener { _, isChecked ->
            viewModel.updateArrivalAlertEnabled(isChecked)
            updateArrivalSettingsVisibility(isChecked)
        }
        
        // Departure alerts switch
        binding.switchDepartureAlerts.setOnCheckedChangeListener { _, isChecked ->
            viewModel.updateDepartureAlertEnabled(isChecked)
            updateDepartureSettingsVisibility(isChecked)
        }
        
        // Arrival time offset inputs
        val arrivalHoursWatcher = createTextWatcher { updateArrivalTimeOffset() }
        val arrivalMinutesWatcher = createTextWatcher { updateArrivalTimeOffset() }
        binding.editTextArrivalHours.addTextChangedListener(arrivalHoursWatcher)
        binding.editTextArrivalMinutes.addTextChangedListener(arrivalMinutesWatcher)
        
        // Departure time offset inputs
        val departureHoursWatcher = createTextWatcher { updateDepartureTimeOffset() }
        val departureMinutesWatcher = createTextWatcher { updateDepartureTimeOffset() }
        binding.editTextDepartureHours.addTextChangedListener(departureHoursWatcher)
        binding.editTextDepartureMinutes.addTextChangedListener(departureMinutesWatcher)
        
        // Departure timing toggle buttons
        binding.toggleGroupDepartureTiming.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                updateDepartureTimeOffset()
            }
        }
    }
    
    private fun createTextWatcher(action: () -> Unit): TextWatcher {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                // Only trigger action if we're not currently updating the UI
                if (!isUpdatingUI) {
                    action()
                }
            }
        }
        textWatchers.add(watcher)
        return watcher
    }
    
    private fun observeViewModel() {
        Log.d("PortSettingsFragment", "Setting up observers")
        
        viewModel.currentSettings.observe(viewLifecycleOwner) { settings ->
            if (settings != null && !isUpdatingUI) {
                Log.d("PortSettingsFragment", "New settings received, updating UI")
                updateUI(settings)
                // Ensure loading is hidden when settings are received
                binding.progressBar.visibility = View.GONE
            }
        }
        
        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            Log.d("PortSettingsFragment", "Loading state changed: $isLoading")
            binding.progressBar.visibility = if (isLoading == true) View.VISIBLE else View.GONE
        }
    }
    
    private fun updateUI(settings: PortSettings) {
        // Set flag to prevent TextWatchers from triggering during UI update
        isUpdatingUI = true
        
        // Disable listeners temporarily to avoid triggering updates
        binding.switchArrivalAlerts.setOnCheckedChangeListener(null)
        binding.switchDepartureAlerts.setOnCheckedChangeListener(null)
        
        // Update switches
        binding.switchArrivalAlerts.isChecked = settings.arrivalAlertEnabled
        binding.switchDepartureAlerts.isChecked = settings.departureAlertEnabled
        
        // Update text fields
        binding.editTextArrivalHours.setText(settings.arrivalTimeOffsetHours.toString())
        binding.editTextArrivalMinutes.setText(settings.arrivalTimeOffsetMinutes.toString())
        
        // Calculate departure settings from the stored values
        val totalDepartureMinutes = settings.departureTimeOffsetHours * 60 + settings.departureTimeOffsetMinutes
        val isBeforeDeparture = totalDepartureMinutes < 0
        val absMinutes = kotlin.math.abs(totalDepartureMinutes)
        val absHours = absMinutes / 60
        val remainingMinutes = absMinutes % 60
        
        binding.editTextDepartureHours.setText(absHours.toString())
        binding.editTextDepartureMinutes.setText(remainingMinutes.toString())
        
        // Set toggle button state
        if (isBeforeDeparture) {
            binding.toggleGroupDepartureTiming.check(binding.buttonBeforeDeparture.id)
        } else {
            binding.toggleGroupDepartureTiming.check(binding.buttonAfterDeparture.id)
        }
        
        // Update visibility
        updateArrivalSettingsVisibility(settings.arrivalAlertEnabled)
        updateDepartureSettingsVisibility(settings.departureAlertEnabled)
        
        // Re-enable listeners
        binding.switchArrivalAlerts.setOnCheckedChangeListener { _, isChecked ->
            viewModel.updateArrivalAlertEnabled(isChecked)
            updateArrivalSettingsVisibility(isChecked)
        }
        
        binding.switchDepartureAlerts.setOnCheckedChangeListener { _, isChecked ->
            viewModel.updateDepartureAlertEnabled(isChecked)
            updateDepartureSettingsVisibility(isChecked)
        }
        
        // Clear the flag after UI update is complete
        isUpdatingUI = false
    }
    
    private fun updateArrivalSettingsVisibility(enabled: Boolean) {
        binding.layoutArrivalSettings.visibility = if (enabled) View.VISIBLE else View.GONE
        binding.layoutArrivalSettings.alpha = if (enabled) 1.0f else 0.5f
    }
    
    private fun updateDepartureSettingsVisibility(enabled: Boolean) {
        binding.layoutDepartureSettings.visibility = if (enabled) View.VISIBLE else View.GONE
        binding.layoutDepartureSettings.alpha = if (enabled) 1.0f else 0.5f
    }
    
    private fun updateArrivalTimeOffset() {
        val hoursText = binding.editTextArrivalHours.text.toString()
        val minutesText = binding.editTextArrivalMinutes.text.toString()
        
        if (hoursText.isNotEmpty() && minutesText.isNotEmpty()) {
            try {
                val hours = hoursText.toInt()
                val minutes = minutesText.toInt()
                if (hours >= 0 && hours <= 48 && minutes >= 0 && minutes < 60) {
                    viewModel.updateArrivalTimeOffset(hours, minutes)
                    binding.textInputLayoutArrivalHours.error = null
                    binding.textInputLayoutArrivalMinutes.error = null
                } else {
                    if (hours < 0 || hours > 48) {
                        binding.textInputLayoutArrivalHours.error = "Tunnit 0-48"
                    } else {
                        binding.textInputLayoutArrivalHours.error = null
                    }
                    if (minutes < 0 || minutes >= 60) {
                        binding.textInputLayoutArrivalMinutes.error = "Minuutit 0-59"
                    } else {
                        binding.textInputLayoutArrivalMinutes.error = null
                    }
                }
            } catch (e: NumberFormatException) {
                binding.textInputLayoutArrivalHours.error = "Virheellinen numero"
                binding.textInputLayoutArrivalMinutes.error = "Virheellinen numero"
            }
        }
    }
    
    private fun updateDepartureTimeOffset() {
        val hoursText = binding.editTextDepartureHours.text.toString()
        val minutesText = binding.editTextDepartureMinutes.text.toString()
        
        if (hoursText.isNotEmpty() && minutesText.isNotEmpty()) {
            try {
                val hours = hoursText.toInt()
                val minutes = minutesText.toInt()
                
                // Validate input ranges for positive values
                if (hours >= 0 && hours <= 48 && minutes >= 0 && minutes < 60) {
                    // Calculate total minutes and apply sign based on toggle
                    val totalMinutes = hours * 60 + minutes
                    val isBeforeDeparture = binding.buttonBeforeDeparture.isChecked
                    
                    // Convert to the storage format (negative for before, positive for after)
                    val signedTotalMinutes = if (isBeforeDeparture) -totalMinutes else totalMinutes
                    val storedHours = signedTotalMinutes / 60
                    val storedMinutes = signedTotalMinutes % 60
                    
                    viewModel.updateDepartureTimeOffset(storedHours, storedMinutes)
                    binding.textInputLayoutDepartureHours.error = null
                    binding.textInputLayoutDepartureMinutes.error = null
                } else {
                    if (hours < 0 || hours > 48) {
                        binding.textInputLayoutDepartureHours.error = "Tunnit 0-48"
                    } else {
                        binding.textInputLayoutDepartureHours.error = null
                    }
                    if (minutes < 0 || minutes >= 60) {
                        binding.textInputLayoutDepartureMinutes.error = "Minuutit 0-59"
                    } else {
                        binding.textInputLayoutDepartureMinutes.error = null
                    }
                }
            } catch (e: NumberFormatException) {
                binding.textInputLayoutDepartureHours.error = "Virheellinen numero"
                binding.textInputLayoutDepartureMinutes.error = "Virheellinen numero"
            }
        }
    }
    
    override fun onDestroyView() {
        // Clear text watchers to prevent memory leaks
        binding.editTextArrivalHours.removeTextChangedListener(textWatchers.getOrNull(0))
        binding.editTextArrivalMinutes.removeTextChangedListener(textWatchers.getOrNull(1))
        binding.editTextDepartureHours.removeTextChangedListener(textWatchers.getOrNull(2))
        binding.editTextDepartureMinutes.removeTextChangedListener(textWatchers.getOrNull(3))
        textWatchers.clear()
        
        super.onDestroyView()
        _binding = null
    }
}
