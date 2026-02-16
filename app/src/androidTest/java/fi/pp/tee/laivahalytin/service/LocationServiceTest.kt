package fi.pp.tee.laivahalytin.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import fi.pp.tee.laivahalytin.util.GeoUtils
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class LocationServiceTest {

    @Test
    fun testDistanceCalculation() {
        // Test distance calculation between Helsinki and Turku (approximately 150km)
        val helsinkiLat = 60.1699
        val helsinkiLon = 24.9384
        val turkuLat = 60.4518
        val turkuLon = 22.2666

        val distance = GeoUtils.calculateDistance(
            helsinkiLat, helsinkiLon, turkuLat, turkuLon
        )

        // Should be approximately 150km, allow 10km tolerance
        assert(abs(distance - 150.0) < 10.0) {
            "Expected distance around 150km, got ${distance}km"
        }
    }

    @Test
    fun testDistanceToNearbyPoint() {
        // Ship near Helsinki (about 1km away)
        val distance = GeoUtils.calculateDistance(
            60.1699, 24.9384,
            60.1799, 24.9384
        )

        // Should be approximately 1km
        assert(distance < 2.0) {
            "Expected distance less than 2km, got ${distance}km"
        }
    }
}
