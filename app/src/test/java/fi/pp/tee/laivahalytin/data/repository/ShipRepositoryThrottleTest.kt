package fi.pp.tee.laivahalytin.data.repository

import fi.pp.tee.laivahalytin.data.storage.FetchTimestamps
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class ShipRepositoryThrottleTest {
    @Test
    fun bypassesThrottleWhenForced() {
        val store = mutableMapOf<String, Long>()
        val ts = FetchTimestamps.ofMap(store)
        ts.setLastFetchMs(FetchTimestamps.KEY_NEARBY_SHIPS, System.currentTimeMillis())
        assertTrue(ShipRepository.shouldFetch(ts, force = true, nowMs = System.currentTimeMillis()))
    }

    @Test
    fun blocksIfWithinThreshold() {
        val store = mutableMapOf<String, Long>()
        val ts = FetchTimestamps.ofMap(store)
        val now = 1_700_000_000_000L
        ts.setLastFetchMs(FetchTimestamps.KEY_NEARBY_SHIPS, now - TimeUnit.MINUTES.toMillis(2))
        assertFalse(ShipRepository.shouldFetch(ts, force = false, nowMs = now))
    }

    @Test
    fun allowsIfBeyondThreshold() {
        val store = mutableMapOf<String, Long>()
        val ts = FetchTimestamps.ofMap(store)
        val now = 1_700_000_000_000L
        ts.setLastFetchMs(FetchTimestamps.KEY_NEARBY_SHIPS, now - TimeUnit.MINUTES.toMillis(6))
        assertTrue(ShipRepository.shouldFetch(ts, force = false, nowMs = now))
    }
}
