package fi.pp.tee.laivahalytin.ui.viewmodel

import fi.pp.tee.laivahalytin.data.model.NearbyShipItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

/**
 * The nearby list is rendered twice per pass — once against the previous position so rows appear
 * without waiting for a GPS fix, then again against the fresh one. Both renders go through
 * [NearbyViewModel.sortedByDistanceFrom], so it must re-derive distances from scratch rather than
 * trusting whatever the incoming items already carry.
 */
class NearbyShipDistanceSortTest {

    private val turku = Pair(60.4518, 22.2666)
    private val helsinki = Pair(60.1699, 24.9384)

    private fun ship(mmsi: Long, latitude: Double, longitude: Double, distance: Double = 0.0) =
        NearbyShipItem(
            mmsi = mmsi,
            name = "Alus $mmsi",
            distance = distance,
            latitude = latitude,
            longitude = longitude,
            lastUpdated = Date(0)
        )

    @Test
    fun sortsNearestFirstFromReference() {
        val nearTurku = ship(1L, 60.4400, 22.2800)
        val nearHelsinki = ship(2L, 60.1700, 24.9400)

        val fromTurku = NearbyViewModel.sortedByDistanceFrom(
            listOf(nearHelsinki, nearTurku), turku
        )
        assertEquals(listOf(1L, 2L), fromTurku.map { it.mmsi })

        val fromHelsinki = NearbyViewModel.sortedByDistanceFrom(
            listOf(nearHelsinki, nearTurku), helsinki
        )
        assertEquals(listOf(2L, 1L), fromHelsinki.map { it.mmsi })
    }

    @Test
    fun recomputesDistanceInsteadOfKeepingStaleValue() {
        // A row carried over from the previous render still holds that render's distance.
        val carriedOver = ship(1L, 60.4400, 22.2800, distance = 8.7)

        val rerendered = NearbyViewModel.sortedByDistanceFrom(listOf(carriedOver), helsinki).single()

        assertNotEquals(8.7, rerendered.distance, 0.01)
        assertTrue(
            "Turku ship seen from Helsinki should be >100 km away, was ${rerendered.distance}",
            rerendered.distance > 100.0
        )
    }

    @Test
    fun leavesEverythingButDistanceUntouched() {
        val original = ship(1L, 60.4400, 22.2800).copy(
            name = "RESCUE LAHITAPIOLAVS",
            destination = "PATROL",
            isBlocked = true
        )

        val rerendered = NearbyViewModel.sortedByDistanceFrom(listOf(original), turku).single()

        assertEquals(original, rerendered.copy(distance = original.distance))
    }

    @Test
    fun handlesEmptyList() {
        assertEquals(emptyList<NearbyShipItem>(), NearbyViewModel.sortedByDistanceFrom(emptyList(), turku))
    }
}
