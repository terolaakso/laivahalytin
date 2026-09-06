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
            portCallDao = app.database.portCallDao(),
            alertHistoryDao = app.database.alertHistoryDao(),
            appSettingsDao = app.database.appSettingsDao(),
            nearbyShipDao = app.database.nearbyShipDao(),
            portDao = app.database.portDao(),
            blockedShipDao = app.database.blockedShipDao(),
            proximityTrackingDao = app.database.proximityTrackingDao(),
            shipRepository = app.shipRepository
        )
    }

    @Test
    fun testAlertServiceCreation() {
        assert(alertService != null)
    }

    @Test
    fun testPortSettingsIntegration() = runBlocking {
        val portId = "FIHEL" // Helsinki port
        val settings = PortSettings(
            portId = portId,
            arrivalTimeOffsetHours = 1,
            arrivalTimeOffsetMinutes = 30,
            departureTimeOffsetHours = 0,
            // Negative means before departure — the round trip must preserve the sign.
            departureTimeOffsetMinutes = -15
        )

        app.database.portSettingsDao().insertPortSettings(settings)

        val retrievedSettings = app.database.portSettingsDao().getPortSettings(portId)
        assert(retrievedSettings != null)
        assert(retrievedSettings?.arrivalTimeOffsetHours == 1)
        assert(retrievedSettings?.arrivalTimeOffsetMinutes == 30)
        assert(retrievedSettings?.departureTimeOffsetMinutes == -15)
    }
}
