package fi.pp.tee.laivahalytin.data.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class LocationRepositoryPolicyTest {
    private val fiveMinutes = TimeUnit.MINUTES.toMillis(5)

    @Test
    fun acceptsRecentAccurateFix() {
        assertTrue(
            LocationRepository.isUsableFix(
                ageMillis = TimeUnit.MINUTES.toMillis(4), accuracyMeters = 20f, maxAgeMillis = fiveMinutes
            )
        )
    }

    @Test
    fun rejectsFixWorseThanAccuracyThreshold() {
        assertFalse(
            LocationRepository.isUsableFix(ageMillis = 0, accuracyMeters = 501f, maxAgeMillis = fiveMinutes)
        )
    }

    @Test
    fun rejectsFixOlderThanFreshnessWindow() {
        assertFalse(
            LocationRepository.isUsableFix(
                ageMillis = TimeUnit.MINUTES.toMillis(6), accuracyMeters = 20f, maxAgeMillis = fiveMinutes
            )
        )
    }

    @Test
    fun backgroundPrefersCachedSatelliteFixForItsWholeLifetime() {
        assertTrue(
            LocationRepository.preferCachedOverNetwork(
                cachedAgeMillis = TimeUnit.HOURS.toMillis(23), background = true
            )
        )
    }

    @Test
    fun foregroundPrefersRecentCachedSatelliteFix() {
        assertTrue(
            LocationRepository.preferCachedOverNetwork(
                cachedAgeMillis = TimeUnit.MINUTES.toMillis(59), background = false
            )
        )
    }

    @Test
    fun foregroundLetsNetworkFixWinOverOldCache() {
        assertFalse(
            LocationRepository.preferCachedOverNetwork(
                cachedAgeMillis = TimeUnit.MINUTES.toMillis(61), background = false
            )
        )
    }

    @Test
    fun expiredCacheIsNeverPreferred() {
        assertFalse(
            LocationRepository.preferCachedOverNetwork(
                cachedAgeMillis = TimeUnit.HOURS.toMillis(25), background = true
            )
        )
    }
}
