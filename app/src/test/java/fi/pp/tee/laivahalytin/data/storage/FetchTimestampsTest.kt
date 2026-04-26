package fi.pp.tee.laivahalytin.data.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class FetchTimestampsTest {
    @Test
    fun defaultValueIsZeroWhenNoStoredTimestamp() {
        val fakeStore = mutableMapOf<String, Long>()
        val ts = FetchTimestamps.ofMap(fakeStore)
        assertEquals(0L, ts.lastFetchMs(FetchTimestamps.KEY_PORT_CALLS))
    }

    @Test
    fun setThenGetRoundTrips() {
        val fakeStore = mutableMapOf<String, Long>()
        val ts = FetchTimestamps.ofMap(fakeStore)
        ts.setLastFetchMs(FetchTimestamps.KEY_NEARBY_SHIPS, 1_700_000_000_000L)
        assertEquals(1_700_000_000_000L, ts.lastFetchMs(FetchTimestamps.KEY_NEARBY_SHIPS))
    }
}
