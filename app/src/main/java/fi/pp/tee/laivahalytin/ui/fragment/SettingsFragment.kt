package fi.pp.tee.laivahalytin.ui.fragment

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
        observeViewModel()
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
    }
    
    private fun checkAndShowPermissions() {
        val permissions = mutableListOf<String>()
        val permissionStatuses = mutableListOf<String>()
        
        // Location permission
        val locationPermission = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        permissions.add("Sijainti: ${if (locationPermission) "Myönnetty" else "Ei myönnetty"}")
        
        // Background location permission
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val backgroundLocationPermission = ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            permissions.add("Taustasisjainti: ${if (backgroundLocationPermission) "Myönnetty" else "Ei myönnetty"}")
        }
        
        // Notification permission
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notificationPermission = ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            permissions.add("Ilmoitukset: ${if (notificationPermission) "Myönnetty" else "Ei myönnetty"}")
        }
        
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Käyttöoikeudet")
            .setMessage(permissions.joinToString("\n"))
            .setPositiveButton("Asetukset") { _, _ ->
                openAppSettings()
            }
            .setNegativeButton("Sulje", null)
            .show()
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
