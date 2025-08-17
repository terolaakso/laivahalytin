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
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.databinding.FragmentSettingsBinding
import fi.pp.tee.laivahalytin.ui.viewmodel.AppSettingsViewModel
import fi.pp.tee.laivahalytin.data.model.AppSettings

class SettingsFragment : Fragment() {
    
    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    
    private val viewModel: AppSettingsViewModel by viewModels()
    
    // Flag to prevent infinite loops when updating UI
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
        // Update permission status when returning to the fragment
        updatePermissionStatus()
    }
    
    private fun observeViewModel() {
        viewModel.currentSettings.observe(viewLifecycleOwner) { settings ->
            if (settings != null && !isUpdatingUI) {
                updateUI(settings)
            }
        }
    }
    
    private fun updateUI(settings: AppSettings) {
        isUpdatingUI = true
        
        // Update switches
        binding.switchNotifications.isChecked = settings.notificationsEnabled
        binding.switchBackgroundSync.isChecked = settings.backgroundSyncEnabled
        
        // Update sync interval slider
        binding.sliderSyncInterval.value = settings.syncIntervalMinutes.toFloat()
        binding.textViewSyncInterval.text = "${settings.syncIntervalMinutes} minuuttia"
        
        // Update distance field
        binding.editTextAlertDistance.setText(settings.alertDistanceKm.toString())
        
        isUpdatingUI = false
    }
    
    private fun setupSettingsControls() {
        // Sync interval slider
        binding.sliderSyncInterval.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isUpdatingUI) {
                val minutes = value.toInt()
                binding.textViewSyncInterval.text = "$minutes minuuttia"
                viewModel.updateSyncInterval(minutes)
            }
        }
        
        // Notifications switch
        binding.switchNotifications.setOnCheckedChangeListener { _, isChecked ->
            if (!isUpdatingUI) {
                viewModel.updateNotificationsEnabled(isChecked)
            }
        }
        
        // Background sync switch
        binding.switchBackgroundSync.setOnCheckedChangeListener { _, isChecked ->
            if (!isUpdatingUI) {
                viewModel.updateBackgroundSyncEnabled(isChecked)
            }
        }
        
        // Distance input handler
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
            } catch (e: NumberFormatException) {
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
        
        // Battery optimization button
        binding.buttonBatteryOptimization?.setOnClickListener {
            showBatteryOptimizationDialog()
        }
        
        // Debug button
        binding.buttonDebugWorker?.setOnClickListener {
            showWorkerStatusDialog()
        }
    }
    
    private fun showWorkerStatusDialog() {
        val app = requireContext().applicationContext as LaivahalytinApplication
        
        try {
            val workInfos = androidx.work.WorkManager.getInstance(requireContext())
                .getWorkInfosForUniqueWork("ship_tracking_work")
                .get()
            
            val message = buildString {
                appendLine("🔧 WorkManager Status:")
                appendLine()
                if (workInfos.isEmpty()) {
                    appendLine("❌ Ei aktiivisia töitä")
                } else {
                    workInfos.forEachIndexed { index, workInfo ->
                        appendLine("Työ ${index + 1}:")
                        appendLine("  Tila: ${workInfo.state}")
                        appendLine("  Yrityskerta: ${workInfo.runAttemptCount}")
                        appendLine("  Tunnisteet: ${workInfo.tags.joinToString()}")
                        if (workInfo.outputData.keyValueMap.isNotEmpty()) {
                            appendLine("  Tulos: ${workInfo.outputData.keyValueMap}")
                        }
                        appendLine()
                    }
                }
                
                val backgroundStatus = app.checkBackgroundRestrictions()
                appendLine("Taustakäsittelyn tila: $backgroundStatus")
                
                val isScheduled = app.isShipTrackingScheduled()
                appendLine("Työ ajastettu: $isScheduled")
            }
            
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("WorkManager Debug")
                .setMessage(message)
                .setPositiveButton("Käynnistä uudelleen") { _, _ ->
                    app.rescheduleShipTracking()
                }
                .setNeutralButton("Testaa heti") { _, _ ->
                    app.checkAlertsImmediately()
                }
                .setNegativeButton("Sulje", null)
                .show()
                
        } catch (e: Exception) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("WorkManager Debug")
                .setMessage("Virhe: ${e.message}")
                .setPositiveButton("OK", null)
                .show()
        }
    }
    
    private fun showBatteryOptimizationDialog() {
        val powerManager = requireContext().getSystemService(PowerManager::class.java)
        val isIgnoringBatteryOptimizations = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            powerManager.isIgnoringBatteryOptimizations(requireContext().packageName)
        } else {
            true
        }
        
        val app = requireContext().applicationContext as LaivahalytinApplication
        val backgroundStatus = app.checkBackgroundRestrictions()
        
        val message = buildString {
            appendLine("📱 Taustakäsittelyn tila:")
            appendLine()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                appendLine("🔋 Akkuoptimointi: ${if (isIgnoringBatteryOptimizations) "✅ Poistettu käytöstä" else "⚠️ Käytössä"}")
            }
            appendLine("⚙️ Taustaprosessit: ${when (backgroundStatus) {
                LaivahalytinApplication.BackgroundStatus.OK -> "✅ Toimii"
                LaivahalytinApplication.BackgroundStatus.BATTERY_OPTIMIZATION_ENABLED -> "⚠️ Rajoitettu"
                LaivahalytinApplication.BackgroundStatus.POSSIBLE_RESTRICTIONS -> "❌ Ongelma"
            }}")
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
        
        if (!isIgnoringBatteryOptimizations && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${requireContext().packageName}")
                }
                startActivity(intent)
            } catch (e: Exception) {
                // If direct intent doesn't work, open battery optimization settings
                try {
                    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    startActivity(intent)
                } catch (e2: Exception) {
                    // Fallback to app settings
                    openAppSettings()
                }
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
        
        // Clear existing permission status views
        binding.layoutPermissionStatus.removeAllViews()
        
        // Add permission status indicators
        addPermissionStatusIndicator("📍 Sijainti", hasLocationPermission)
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            addPermissionStatusIndicator("🌍 Taustasijainti", hasBackgroundLocationPermission)
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addPermissionStatusIndicator("🔔 Ilmoitukset", hasNotificationPermission)
        }
        
        // Show/hide background location request button
        val shouldShowBackgroundButton = hasLocationPermission && 
                !hasBackgroundLocationPermission && 
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        
        binding.buttonRequestBackgroundLocation.visibility = if (shouldShowBackgroundButton) {
            View.VISIBLE
        } else {
            View.GONE
        }
        
        // Update battery optimization status
        updateBatteryOptimizationStatus()
    }
    
    private fun updateBatteryOptimizationStatus() {
        val powerManager = requireContext().getSystemService(PowerManager::class.java)
        val isIgnoringBatteryOptimizations = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            powerManager.isIgnoringBatteryOptimizations(requireContext().packageName)
        } else {
            true
        }
        
        // Add battery optimization status
        val batteryStatusText = TextView(requireContext()).apply {
            text = "🔋 Akkuoptimointi: ${if (isIgnoringBatteryOptimizations) "✅ Poistettu käytöstä" else "⚠️ Käytössä (voi estää taustahälytykset)"}"
            textSize = 14f
            setTextColor(ContextCompat.getColor(requireContext(), 
                if (isIgnoringBatteryOptimizations) android.R.color.system_accent1_600 else android.R.color.system_error_600))
            setPadding(0, 8, 0, 8)
        }
        binding.layoutPermissionStatus.addView(batteryStatusText)
        
        // Show/hide battery optimization button
        binding.buttonBatteryOptimization?.visibility = if (!isIgnoringBatteryOptimizations && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }
    
    private fun addPermissionStatusIndicator(name: String, granted: Boolean) {
        val statusText = TextView(requireContext()).apply {
            text = "$name: ${if (granted) "✅ Myönnetty" else "❌ Ei myönnetty"}"
            textSize = 14f
            setTextColor(ContextCompat.getColor(requireContext(), 
                if (granted) android.R.color.system_accent1_600 else android.R.color.system_error_600))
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
        
        // Build permission status list
        permissions.add("📍 Sijainti: ${if (hasLocationPermission) "✅ Myönnetty" else "❌ Ei myönnetty"}")
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            permissions.add("🌍 Taustasijainti: ${if (hasBackgroundLocationPermission) "✅ Myönnetty" else "⚠️ Ei myönnetty"}")
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add("🔔 Ilmoitukset: ${if (hasNotificationPermission) "✅ Myönnetty" else "❌ Ei myönnetty"}")
        }
        
        // Add recommendation text if background location is missing
        var message = permissions.joinToString("\n")
        if (hasLocationPermission && !hasBackgroundLocationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            message += "\n\n💡 Taustasijaintioikeus parantaa hälytysten luotettavuutta taustalla."
        }
        
        val dialogBuilder = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Käyttöoikeudet")
            .setMessage(message)
            .setNegativeButton("Sulje", null)
        
        // Add action buttons based on permission status
        if (!hasLocationPermission || !hasNotificationPermission) {
            dialogBuilder.setPositiveButton("Avaa asetukset") { _, _ ->
                openAppSettings()
            }
        } else if (hasLocationPermission && !hasBackgroundLocationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
        // Call the MainActivity method to request background location permission
        val mainActivity = requireActivity() as? fi.pp.tee.laivahalytin.ui.MainActivity
        mainActivity?.requestBackgroundLocationIfNeeded()
    }
    
    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", requireContext().packageName, null)
        }
        startActivity(intent)
    }
    
    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
