package fi.pp.tee.laivahalytin.service

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.pp.tee.laivahalytin.service.LocationService
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class LocationServiceTest {

    private lateinit var context: Context
    private lateinit var locationService: LocationService

    @Before
    fun setup() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        locationService = LocationService(context)
    }

    @Test
    fun testDistanceCalculation() {
        // Test distance calculation between Helsinki and Turku (approximately 150km)
        val helsinkiLat = 60.1699
        val helsinkiLon = 24.9384
        val turkuLat = 60.4518
        val turkuLon = 22.2666

        val distance = locationService.calculateDistance(
            helsinkiLat, helsinkiLon, turkuLat, turkuLon
        )

        // Should be approximately 150km, allow 10km tolerance
        assert(abs(distance - 150.0) < 10.0) {
            "Expected distance around 150km, got ${distance}km"
        }
    }

    @Test
    fun testDistanceToShip() {
        val userLocation = LocationService.UserLocation(
            latitude = 60.1699,
            longitude = 24.9384
        )

        // Ship near Helsinki (about 1km away)
        val shipLat = 60.1799
        val shipLon = 24.9384

        val distance = locationService.calculateDistanceToShip(
            userLocation, shipLat, shipLon
        )

        // Should be approximately 1km
        assert(distance < 2.0) {
            "Expected distance less than 2km, got ${distance}km"
        }
    }

    @Test
    fun testPermissionCheck() {
        // This test just verifies the method doesn't crash
        val hasPermission = locationService.hasLocationPermission()
        // Result depends on device/emulator permission state
        // Just verify it returns a boolean without crashing
        assert(hasPermission is Boolean)
    }
}
