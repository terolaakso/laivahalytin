package fi.pp.tee.laivahalytin.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayoutMediator
import fi.pp.tee.laivahalytin.R
import fi.pp.tee.laivahalytin.databinding.ActivityMainBinding
import fi.pp.tee.laivahalytin.ui.fragment.ShipsFragment
import fi.pp.tee.laivahalytin.ui.fragment.NearbyFragment
import fi.pp.tee.laivahalytin.ui.fragment.PortsFragment
import fi.pp.tee.laivahalytin.ui.fragment.SettingsFragment

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val locationPermissionGranted =
            permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val notificationPermissionGranted =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissions[Manifest.permission.POST_NOTIFICATIONS] == true
            } else {
                true
            }

        if (!locationPermissionGranted) {
            Snackbar.make(
                binding.root,
                "Sijaintioikeus vaaditaan hälytysten toimintaan",
                Snackbar.LENGTH_LONG
            ).show()
        } else {
            checkBackgroundLocationPermission()
        }

        if (!notificationPermissionGranted) {
            Snackbar.make(
                binding.root,
                "Ilmoitusoikeus vaaditaan hälytysten toimintaan",
                Snackbar.LENGTH_LONG
            ).show()
        }
    }

    private val requestBackgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) {
            Snackbar.make(
                binding.root,
                "Taustasijaintioikeus parantaa hälytysten luotettavuutta",
                Snackbar.LENGTH_LONG
            ).setAction("Tietoa") {
                showBackgroundLocationExplanation()
            }.show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupWindowInsets()
        setupViewPager()
        checkPermissions()
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, insets.top, 0, insets.bottom)
            windowInsets
        }
    }

    private fun setupViewPager() {
        val adapter = MainPagerAdapter(this)
        binding.viewPager.adapter = adapter

        TabLayoutMediator(binding.tabLayout, binding.viewPager) { tab, position ->
            tab.text = when (position) {
                0 -> getString(R.string.nav_nearby)
                1 -> getString(R.string.nav_ships)
                2 -> getString(R.string.nav_ports)
                3 -> getString(R.string.nav_settings)
                else -> ""
            }
        }.attach()
    }

    private fun checkPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (permissionsToRequest.isNotEmpty()) {
            requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
        } else {
            checkBackgroundLocationPermission()
        }
    }

    /**
     * Asks for background location if foreground location is granted but background is not. Does
     * nothing before Android 10, where background location is not a separate permission.
     */
    private fun checkBackgroundLocationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // The system only grants background location once foreground location is held.
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
            ) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    // Explained before the request, since the user must pick "Salli aina" in Settings.
                    showBackgroundLocationExplanation()
                }
            }
        }
    }

    private fun showBackgroundLocationExplanation() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Taustasijaintioikeus")
            .setMessage(
                "Sovellus voi lähettää tarkempia hälytyksia, jos se saa käyttää sijaintia myös taustalla. " +
                "Tämä mahdollistaa hälytysten toiminnan myös silloin, kun sovellus ei ole aktiivisena.\n\n" +
                "Voit myöntää oikeuden asetuksista valitsemalla \"Salli aina\"."
            )
            .setPositiveButton("Myönnä oikeus") { _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    requestBackgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
            }
            .setNegativeButton("Ehkä myöhemmin", null)
            .show()
    }

    fun hasAllOptimalPermissions(): Boolean {
        val hasLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        
        val hasNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        
        val hasBackgroundLocation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        } else {
            true // Not required on older versions
        }
        
        return hasLocation && hasNotifications && hasBackgroundLocation
    }

    fun hasMinimumPermissions(): Boolean {
        val hasLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        
        val hasNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        
        return hasLocation && hasNotifications
    }

    fun requestBackgroundLocationIfNeeded() {
        checkBackgroundLocationPermission()
    }

    private class MainPagerAdapter(activity: MainActivity) : FragmentStateAdapter(activity) {
        override fun getItemCount(): Int = 4

        override fun createFragment(position: Int): Fragment {
            return when (position) {
                0 -> NearbyFragment()
                1 -> ShipsFragment()
                2 -> PortsFragment()
                3 -> SettingsFragment()
                else -> throw IllegalArgumentException("Invalid position $position")
            }
        }
    }
}
