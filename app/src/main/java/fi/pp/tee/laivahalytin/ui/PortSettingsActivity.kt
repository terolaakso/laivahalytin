package fi.pp.tee.laivahalytin.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import fi.pp.tee.laivahalytin.databinding.ActivityPortSettingsBinding
import fi.pp.tee.laivahalytin.ui.fragment.PortSettingsFragment

class PortSettingsActivity : AppCompatActivity() {
    
    private lateinit var binding: ActivityPortSettingsBinding
    
    companion object {
        const val EXTRA_PORT_ID = "port_id"
        const val EXTRA_PORT_NAME = "port_name"
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        binding = ActivityPortSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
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
}
