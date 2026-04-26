package fi.pp.tee.laivahalytin.data.repository

import fi.pp.tee.laivahalytin.data.storage.FetchTimestamps
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class PortRepositoryThrottleTest {
    @Test
    fun bypassesThrottleWhenForced() {
        val store = mutableMapOf<String, Long>()
        val ts = FetchTimestamps.ofMap(store)
        ts.setLastFetchMs(FetchTimestamps.KEY_PORT_CALLS, System.currentTimeMillis())
        assertTrue(PortRepository.shouldFetch(ts, force = true, nowMs = System.currentTimeMillis()))
    }

    @Test
    fun blocksIfWithinThreshold() {
        val store = mutableMapOf<String, Long>()
        val ts = FetchTimestamps.ofMap(store)
        val now = 1_700_000_000_000L
        ts.setLastFetchMs(FetchTimestamps.KEY_PORT_CALLS, now - TimeUnit.MINUTES.toMillis(15))
        assertFalse(PortRepository.shouldFetch(ts, force = false, nowMs = now))
    }

    @Test
    fun allowsIfBeyondThreshold() {
        val store = mutableMapOf<String, Long>()
        val ts = FetchTimestamps.ofMap(store)
        val now = 1_700_000_000_000L
        ts.setLastFetchMs(FetchTimestamps.KEY_PORT_CALLS, now - TimeUnit.MINUTES.toMillis(31))
        assertTrue(PortRepository.shouldFetch(ts, force = false, nowMs = now))
    }
}
