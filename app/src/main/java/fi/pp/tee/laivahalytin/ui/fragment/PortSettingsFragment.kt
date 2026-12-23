package fi.pp.tee.laivahalytin.ui.fragment

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.google.android.material.textfield.TextInputLayout
import fi.pp.tee.laivahalytin.data.model.PortSettings
import fi.pp.tee.laivahalytin.databinding.FragmentPortSettingsBinding
import fi.pp.tee.laivahalytin.ui.viewmodel.PortSettingsViewModel

class PortSettingsFragment : Fragment() {

    private var _binding: FragmentPortSettingsBinding? = null
    private val binding get() = _binding!!

    private val viewModel: PortSettingsViewModel by viewModels()

    // Held so onDestroyView can detach them; order matches the fields they were attached to.
    private val textWatchers = mutableListOf<TextWatcher>()

    // Keeps UI writes and ViewModel updates from triggering each other: set while updateUI fills
    // in the controls, and while a commit publishes values the controls already show.
    private var isUpdatingUI = false

    // Whether this view has been given the stored settings yet. Until then it holds the layout's
    // placeholders, partly overwritten by view state restoration, and must not be saved.
    private var areSettingsShown = false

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
        setupMonitorSwitch()
        setupControls()
        observeViewModel()

        viewModel.loadPortSettings(portId)
    }

    private fun setupHeader() {
        binding.textViewPortName.text = portName
        binding.buttonBack.setOnClickListener {
            requireActivity().finish()
        }
    }

    private fun setupMonitorSwitch() {
        binding.switchMonitorPort.setOnCheckedChangeListener { _, isChecked ->
            if (!isUpdatingUI) {
                viewModel.toggleMonitoring(isChecked)
            }
        }
    }

    private fun setupControls() {
        val arrivalHoursWatcher = createTextWatcher { validateArrival() }
        val arrivalMinutesWatcher = createTextWatcher { validateArrival() }
        binding.editTextArrivalHours.addTextChangedListener(arrivalHoursWatcher)
        binding.editTextArrivalMinutes.addTextChangedListener(arrivalMinutesWatcher)

        val departureHoursWatcher = createTextWatcher { validateDeparture() }
        val departureMinutesWatcher = createTextWatcher { validateDeparture() }
        binding.editTextDepartureHours.addTextChangedListener(departureHoursWatcher)
        binding.editTextDepartureMinutes.addTextChangedListener(departureMinutesWatcher)

        // Typing only validates. Saving per keystroke would put half-typed values into force, and
        // emptying a field would leave its last digit there.
        for (field in offsetFields()) {
            field.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) commitTimeOffsets() }
            field.setOnEditorActionListener { _, _, _ ->
                commitTimeOffsets()
                false // Let the default action move on or hide the keyboard
            }
        }

        // The before/after choice is part of the offset, so save it on toggle too.
        binding.toggleGroupDepartureTiming.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked && !isUpdatingUI) {
                commitTimeOffsets()
            }
        }
    }

    private fun offsetFields(): List<EditText> = listOf(
        binding.editTextArrivalHours,
        binding.editTextArrivalMinutes,
        binding.editTextDepartureHours,
        binding.editTextDepartureMinutes
    )

    private fun createTextWatcher(action: () -> Unit): TextWatcher {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                action()
            }
        }
        textWatchers.add(watcher)
        return watcher
    }

    override fun onPause() {
        super.onPause()
        // Leaving the screen does not take focus away from the field.
        commitTimeOffsets()
    }

    private fun observeViewModel() {
        Log.d("PortSettingsFragment", "Setting up observers")

        viewModel.currentSettings.observe(viewLifecycleOwner) { settings ->
            if (settings != null && !isUpdatingUI) {
                Log.d("PortSettingsFragment", "New settings received, updating UI")
                updateUI(settings)
                binding.progressBar.visibility = View.GONE
            }
        }

        viewModel.isMonitoring.observe(viewLifecycleOwner) { isMonitoring ->
            isUpdatingUI = true
            binding.switchMonitorPort.isChecked = isMonitoring
            updateSettingsCardsEnabled(isMonitoring)
            isUpdatingUI = false
        }

        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            Log.d("PortSettingsFragment", "Loading state changed: $isLoading")
            binding.progressBar.visibility = if (isLoading == true) View.VISIBLE else View.GONE
        }
    }

    private fun updateSettingsCardsEnabled(enabled: Boolean) {
        val alpha = if (enabled) 1.0f else 0.38f
        binding.cardArrival.alpha = alpha
        binding.cardDeparture.alpha = alpha
        setViewAndChildrenEnabled(binding.layoutArrivalSettings, enabled)
        setViewAndChildrenEnabled(binding.layoutDepartureSettings, enabled)
    }

    private fun setViewAndChildrenEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                setViewAndChildrenEnabled(view.getChildAt(i), enabled)
            }
        }
    }

    private fun updateUI(settings: PortSettings) {
        isUpdatingUI = true

        binding.editTextArrivalHours.setText(settings.arrivalTimeOffsetHours.toString())
        binding.editTextArrivalMinutes.setText(settings.arrivalTimeOffsetMinutes.toString())

        // Storage keeps a signed offset; the UI splits it into a magnitude plus a before/after
        // toggle, so unpack the sign here and re-apply it in validateDeparture.
        val totalDepartureMinutes = settings.departureTimeOffsetHours * 60 + settings.departureTimeOffsetMinutes
        val isBeforeDeparture = totalDepartureMinutes < 0
        val absMinutes = kotlin.math.abs(totalDepartureMinutes)
        val absHours = absMinutes / 60
        val remainingMinutes = absMinutes % 60

        binding.editTextDepartureHours.setText(absHours.toString())
        binding.editTextDepartureMinutes.setText(remainingMinutes.toString())

        if (isBeforeDeparture) {
            binding.toggleGroupDepartureTiming.check(binding.buttonBeforeDeparture.id)
        } else {
            binding.toggleGroupDepartureTiming.check(binding.buttonAfterDeparture.id)
        }

        areSettingsShown = true
        isUpdatingUI = false
    }

    /**
     * Saves the offsets as typed. An emptied field returns to the value in force; an offset with
     * an error is not saved.
     */
    private fun commitTimeOffsets() {
        val current = viewModel.currentSettings.value
        if (current == null || !areSettingsShown) return

        val currentArrival = current.arrivalTimeOffsetHours * 60 + current.arrivalTimeOffsetMinutes
        val currentDeparture = current.departureTimeOffsetHours * 60 + current.departureTimeOffsetMinutes
        val currentDepartureAbs = kotlin.math.abs(currentDeparture)

        fillIfEmpty(binding.editTextArrivalHours, currentArrival / 60)
        fillIfEmpty(binding.editTextArrivalMinutes, currentArrival % 60)
        fillIfEmpty(binding.editTextDepartureHours, currentDepartureAbs / 60)
        fillIfEmpty(binding.editTextDepartureMinutes, currentDepartureAbs % 60)

        isUpdatingUI = true
        viewModel.updateTimeOffsets(
            arrivalMinutes = validateArrival() ?: currentArrival,
            departureMinutes = validateDeparture() ?: currentDeparture
        )
        isUpdatingUI = false
    }

    private fun fillIfEmpty(field: EditText, value: Int) {
        if (field.text.isNullOrEmpty()) field.setText(value.toString())
    }

    /** The arrival offset in minutes as typed, or null if a field is empty or shows an error. */
    private fun validateArrival(): Int? = validateOffset(
        validateHours(binding.editTextArrivalHours, binding.textInputLayoutArrivalHours),
        validateMinutes(binding.editTextArrivalMinutes, binding.textInputLayoutArrivalMinutes)
    )

    /** As [validateArrival], but signed: negative for before departure, positive for after. */
    private fun validateDeparture(): Int? {
        val total = validateOffset(
            validateHours(binding.editTextDepartureHours, binding.textInputLayoutDepartureHours),
            validateMinutes(binding.editTextDepartureMinutes, binding.textInputLayoutDepartureMinutes)
        ) ?: return null
        return if (binding.buttonBeforeDeparture.isChecked) -total else total
    }

    private fun validateOffset(hours: Int?, minutes: Int?): Int? =
        if (hours != null && minutes != null) hours * 60 + minutes else null

    private fun validateHours(field: EditText, layout: TextInputLayout): Int? =
        validateNumber(field, layout, max = 48, message = "Tunnit 0-48")

    private fun validateMinutes(field: EditText, layout: TextInputLayout): Int? =
        validateNumber(field, layout, max = 59, message = "Minuutit 0-59")

    private fun validateNumber(field: EditText, layout: TextInputLayout, max: Int, message: String): Int? {
        val text = field.text.toString()
        val value = text.toIntOrNull()?.takeIf { it in 0..max }
        layout.error = if (value == null && text.isNotEmpty()) message else null
        return value
    }

    override fun onDestroyView() {
        binding.editTextArrivalHours.removeTextChangedListener(textWatchers.getOrNull(0))
        binding.editTextArrivalMinutes.removeTextChangedListener(textWatchers.getOrNull(1))
        binding.editTextDepartureHours.removeTextChangedListener(textWatchers.getOrNull(2))
        binding.editTextDepartureMinutes.removeTextChangedListener(textWatchers.getOrNull(3))
        textWatchers.clear()
        offsetFields().forEach { it.onFocusChangeListener = null }
        areSettingsShown = false

        super.onDestroyView()
        _binding = null
    }
}
