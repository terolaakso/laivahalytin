package fi.pp.tee.laivahalytin.ui.fragment

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.R
import fi.pp.tee.laivahalytin.data.model.AppSettings
import fi.pp.tee.laivahalytin.databinding.FragmentSettingsBinding
import fi.pp.tee.laivahalytin.service.AlarmManagerScheduler
import fi.pp.tee.laivahalytin.ui.viewmodel.AppSettingsViewModel

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AppSettingsViewModel by viewModels()

    // Suppresses the control listeners while updateUI writes to them, so a programmatic
    // write doesn't loop back into the ViewModel as if the user had made it.
    private var isUpdatingUI = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupSettingsControls()
        setupPermissionsButton()
        updatePermissionStatus()
        observeViewModel()
    }

    override fun onResume() {
        super.onResume()
        // Permissions and battery settings can be changed outside the app, so re-read on return.
        updatePermissionStatus()
        updateAlarmManagerStatus()
    }

    private fun observeViewModel() {
        viewModel.currentSettings.observe(viewLifecycleOwner) { settings ->
            if (settings != null && !isUpdatingUI) {
                updateUI(settings)
            }
        }

        viewModel.selectedShip.observe(viewLifecycleOwner) { ship ->
            updateSelectedShipDisplay(ship)
        }
    }

    private fun updateUI(settings: AppSettings) {
        isUpdatingUI = true

        binding.switchNotifications.isChecked = settings.notificationsEnabled
        binding.switchUseShipAsLocation.isChecked = settings.useShipAsLocation

        binding.editTextAlertDistance.setText(settings.alertDistanceKm.toString())

        updateLocationModeStatus(settings.useShipAsLocation)

        isUpdatingUI = false
    }

    private fun updateLocationModeStatus(useShipAsLocation: Boolean) {
        val statusText = if (useShipAsLocation) {
            getString(R.string.ship_location_mode_active)
        } else {
            getString(R.string.gps_location_mode_active)
        }
        binding.textLocationModeStatus.text = statusText
    }

    private fun updateSelectedShipDisplay(ship: fi.pp.tee.laivahalytin.data.model.NearbyShip?) {
        if (ship != null) {
            binding.labelSelectedShip.visibility = View.VISIBLE
            binding.layoutSelectedShipInfo.visibility = View.VISIBLE
            binding.textNoShipSelected.visibility = View.GONE

            binding.textSelectedShipName.text = ship.name
            binding.textSelectedShipMmsi.text = "MMSI: ${ship.mmsi}"
        } else {
            binding.labelSelectedShip.visibility = View.GONE
            binding.layoutSelectedShipInfo.visibility = View.GONE
            binding.textNoShipSelected.visibility = View.VISIBLE
        }
    }

    private fun setupSettingsControls() {
        binding.switchNotifications.setOnCheckedChangeListener { _, isChecked ->
            if (!isUpdatingUI) {
                viewModel.updateNotificationsEnabled(isChecked)
            }
        }

        binding.switchUseShipAsLocation.setOnCheckedChangeListener { _, isChecked ->
            if (!isUpdatingUI) {
                viewModel.setUseShipAsLocation(isChecked)
            }
        }

        binding.buttonClearSelectedShip.setOnClickListener {
            viewModel.clearSelectedShip()
        }

        binding.editTextAlertDistance.addTextChangedListener(createDistanceWatcher())
    }

    private fun createDistanceWatcher(): TextWatcher {
        return object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!isUpdatingUI) {
                    updateDistance(s.toString())
                }
            }
        }
    }

    private fun updateDistance(distanceText: String) {
        if (distanceText.isNotEmpty()) {
            try {
                val distance = distanceText.toDouble()
                if (distance >= 0 && distance <= 1000) {
                    viewModel.updateAlertDistance(distance)
                    binding.textInputLayoutAlertDistance.error = null
                } else {
                    binding.textInputLayoutAlertDistance.error = "Etäisyyden tulee olla 0-1000 km"
                }
            } catch (_: NumberFormatException) {
                binding.textInputLayoutAlertDistance.error = "Virheellinen numero"
            }
        } else {
            binding.textInputLayoutAlertDistance.error = null
        }
    }

    private fun setupPermissionsButton() {
        binding.buttonPermissions.setOnClickListener {
            checkAndShowPermissions()
        }

        binding.buttonRequestBackgroundLocation.setOnClickListener {
            requestBackgroundLocationPermission()
        }

        binding.buttonBatteryOptimization.setOnClickListener {
            showBatteryOptimizationDialog()
        }

    }

    private fun showBatteryOptimizationDialog() {
        val powerManager = requireContext().getSystemService(PowerManager::class.java)
        val isIgnoringBatteryOptimizations =
            powerManager.isIgnoringBatteryOptimizations(requireContext().packageName)

        val app = requireContext().applicationContext as LaivahalytinApplication
        val backgroundStatus = app.checkBackgroundRestrictions()

        val message = buildString {
            appendLine("📱 Taustakäsittelyn tila:")
            appendLine()
            appendLine("🔋 Akkuoptimointi: ${if (isIgnoringBatteryOptimizations) "✅ Poistettu käytöstä" else "⚠️ Käytössä"}")
            appendLine(
                "⚙️ Taustaprosessit: ${
                    when (backgroundStatus) {
                        LaivahalytinApplication.BackgroundStatus.OK -> "✅ Toimii"
                        LaivahalytinApplication.BackgroundStatus.BATTERY_OPTIMIZATION_ENABLED -> "⚠️ Rajoitettu"
                        LaivahalytinApplication.BackgroundStatus.POSSIBLE_RESTRICTIONS -> "❌ Ongelma"
                    }
                }"
            )
            appendLine()
            if (!isIgnoringBatteryOptimizations || backgroundStatus != LaivahalytinApplication.BackgroundStatus.OK) {
                appendLine("💡 Taustahälytykset toimivat parhaiten kun:")
                appendLine("• Akkuoptimointi on poistettu käytöstä")
                appendLine("• Sovellus ei ole 'lepotilassa'")
                appendLine("• Automaattinen käynnistys on sallittu")
            }
        }

        val dialogBuilder = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Taustakäsittely")
            .setMessage(message)
            .setNegativeButton("Sulje", null)

        if (!isIgnoringBatteryOptimizations) {
            dialogBuilder.setPositiveButton("Poista akkuoptimointi") { _, _ ->
                requestIgnoreBatteryOptimizations()
            }
        }

        dialogBuilder.setNeutralButton("Sovelluksen asetukset") { _, _ ->
            openAppSettings()
        }

        dialogBuilder.show()
    }

    private fun requestIgnoreBatteryOptimizations() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = "package:${requireContext().packageName}".toUri()
            }
            startActivity(intent)
        } catch (_: Exception) {
            // Some OEM builds refuse the direct request intent; fall back to the settings
            // screens, which are progressively less specific but always resolvable.
            try {
                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                startActivity(intent)
            } catch (_: Exception) {
                openAppSettings()
            }
        }
    }

    private fun updatePermissionStatus() {
        val hasLocationPermission = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val hasBackgroundLocationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true // Not required on older versions
        }

        val hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        binding.layoutPermissionStatus.removeAllViews()

        addPermissionStatusIndicator("📍 Sijainti", hasLocationPermission)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            addPermissionStatusIndicator("🌍 Taustasijainti", hasBackgroundLocationPermission)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addPermissionStatusIndicator("🔔 Ilmoitukset", hasNotificationPermission)
        }

        // Android only grants background location after foreground location is already held.
        val shouldShowBackgroundButton = hasLocationPermission &&
                !hasBackgroundLocationPermission

        binding.buttonRequestBackgroundLocation.visibility = if (shouldShowBackgroundButton) {
            View.VISIBLE
        } else {
            View.GONE
        }

        updateBatteryOptimizationStatus()
    }

    private fun updateBatteryOptimizationStatus() {
        val powerManager = requireContext().getSystemService(PowerManager::class.java)
        val isIgnoringBatteryOptimizations =
            powerManager.isIgnoringBatteryOptimizations(requireContext().packageName)

        val batteryStatusText = TextView(requireContext()).apply {
            text =
                "🔋 Akkuoptimointi: ${if (isIgnoringBatteryOptimizations) "✅ Poistettu käytöstä" else "⚠️ Käytössä (voi estää taustahälytykset)"}"
            textSize = 14f
            setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (isIgnoringBatteryOptimizations) android.R.color.system_accent1_600 else android.R.color.system_error_600
                )
            )
            setPadding(0, 8, 0, 8)
        }
        binding.layoutPermissionStatus.addView(batteryStatusText)

        binding.buttonBatteryOptimization.visibility =
            if (!isIgnoringBatteryOptimizations) {
                View.VISIBLE
            } else {
                View.GONE
            }
    }

    private fun addPermissionStatusIndicator(name: String, granted: Boolean) {
        val statusText = TextView(requireContext()).apply {
            text = "$name: ${if (granted) "✅ Myönnetty" else "❌ Ei myönnetty"}"
            textSize = 14f
            setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (granted) android.R.color.system_accent1_600 else android.R.color.system_error_600
                )
            )
            setPadding(0, 8, 0, 8)
        }
        binding.layoutPermissionStatus.addView(statusText)
    }

    private fun checkAndShowPermissions() {
        val permissions = mutableListOf<String>()
        val hasLocationPermission = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val hasBackgroundLocationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true // Not required on older versions
        }

        val hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        permissions.add("📍 Sijainti: ${if (hasLocationPermission) "✅ Myönnetty" else "❌ Ei myönnetty"}")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            permissions.add("🌍 Taustasijainti: ${if (hasBackgroundLocationPermission) "✅ Myönnetty" else "⚠️ Ei myönnetty"}")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add("🔔 Ilmoitukset: ${if (hasNotificationPermission) "✅ Myönnetty" else "❌ Ei myönnetty"}")
        }

        var message = permissions.joinToString("\n")
        if (hasLocationPermission && !hasBackgroundLocationPermission) {
            message += "\n\n💡 Taustasijaintioikeus parantaa hälytysten luotettavuutta taustalla."
        }

        val dialogBuilder = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Käyttöoikeudet")
            .setMessage(message)
            .setNegativeButton("Sulje", null)

        if (!hasLocationPermission || !hasNotificationPermission) {
            dialogBuilder.setPositiveButton("Avaa asetukset") { _, _ ->
                openAppSettings()
            }
        } else if (!hasBackgroundLocationPermission) {
            dialogBuilder.setPositiveButton("Pyydä taustaoikeutta") { _, _ ->
                requestBackgroundLocationPermission()
            }
            dialogBuilder.setNeutralButton("Avaa asetukset") { _, _ ->
                openAppSettings()
            }
        } else {
            dialogBuilder.setPositiveButton("Avaa asetukset") { _, _ ->
                openAppSettings()
            }
        }

        dialogBuilder.show()
    }

    private fun requestBackgroundLocationPermission() {
        // The permission launcher is registered on the activity, so the request goes through it.
        val mainActivity = requireActivity() as? fi.pp.tee.laivahalytin.ui.MainActivity
        mainActivity?.requestBackgroundLocationIfNeeded()
    }

    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", requireContext().packageName, null)
        }
        startActivity(intent)
    }

    private fun updateAlarmManagerStatus() {
        val scheduler = AlarmManagerScheduler(requireContext())
        val canSchedule = scheduler.canScheduleExactAlarms()

        val statusText = if (canSchedule) {
            "✅ AlarmManager käytössä - luotettava ajastus"
        } else {
            "⚠️ Tarkkojen hälytysten oikeus puuttuu"
        }

        binding.textAlarmManagerStatus.text = statusText
        binding.textAlarmManagerStatus.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (canSchedule) android.R.color.system_accent1_600 else android.R.color.system_error_600
            )
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
