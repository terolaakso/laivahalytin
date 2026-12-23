package fi.pp.tee.laivahalytin.ui

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import fi.pp.tee.laivahalytin.databinding.ActivityPortSettingsBinding
import fi.pp.tee.laivahalytin.ui.fragment.PortSettingsFragment

class PortSettingsActivity : AppCompatActivity() {
    
    private lateinit var binding: ActivityPortSettingsBinding
    
    companion object {
        const val EXTRA_PORT_ID = "port_id"
        const val EXTRA_PORT_NAME = "port_name"
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        
        binding = ActivityPortSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupWindowInsets()
        
        val portId = intent.getStringExtra(EXTRA_PORT_ID) ?: return
        val portName = intent.getStringExtra(EXTRA_PORT_NAME) ?: return
        
        if (savedInstanceState == null) {
            val fragment = PortSettingsFragment().apply {
                arguments = Bundle().apply {
                    putString("portId", portId)
                    putString("portName", portName)
                }
            }
            
            supportFragmentManager.beginTransaction()
                .replace(binding.fragmentContainer.id, fragment)
                .commit()
        }
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, windowInsets ->
            // An edge-to-edge window is not resized for the keyboard, so without ime() the
            // lowest input fields could end up behind it.
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            windowInsets
        }
    }
}
