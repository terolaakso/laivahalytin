package fi.pp.tee.laivahalytin.service

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.PortSettings
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlertServiceTest {
    
    private lateinit var context: Context
    private lateinit var app: LaivahalytinApplication
    private lateinit var alertService: AlertService
    
    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        app = context as LaivahalytinApplication
        
        alertService = AlertService(
            context = context,
            apiService = app.apiService,
            portSettingsDao = app.database.portSettingsDao(),
            portCallDao = app.database.portCallDao(),
            alertHistoryDao = app.database.alertHistoryDao(),
            appSettingsDao = app.database.appSettingsDao(),
            shipLocationDao = app.database.shipLocationDao(),
            shipInRadiusDao = app.database.shipInRadiusDao(),
            portDao = app.database.portDao()
        )
    }
    
    @Test
    fun testAlertServiceCreation() {
        // Simple test to verify AlertService can be created
        assert(alertService != null)
    }
    
    @Test
    fun testPortSettingsIntegration() = runBlocking {
        // Test that we can save and retrieve port settings
        val portId = "FIHEL" // Helsinki port
        val settings = PortSettings(
            portId = portId,
            arrivalAlertEnabled = true,
            departureAlertEnabled = true,
            arrivalTimeOffsetHours = 1,
            arrivalTimeOffsetMinutes = 30,
            departureTimeOffsetHours = 0,
            departureTimeOffsetMinutes = -15 // 15 minutes before departure
        )
        
        app.database.portSettingsDao().insertPortSettings(settings)
        
        val retrievedSettings = app.database.portSettingsDao().getPortSettings(portId)
        assert(retrievedSettings != null)
        assert(retrievedSettings?.arrivalAlertEnabled == true)
        assert(retrievedSettings?.departureAlertEnabled == true)
        assert(retrievedSettings?.arrivalTimeOffsetHours == 1)
        assert(retrievedSettings?.arrivalTimeOffsetMinutes == 30)
        assert(retrievedSettings?.departureTimeOffsetMinutes == -15)
    }
}
