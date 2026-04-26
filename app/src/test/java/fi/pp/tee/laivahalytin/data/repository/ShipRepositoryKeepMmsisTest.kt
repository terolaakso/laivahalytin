package fi.pp.tee.laivahalytin.data.repository

import fi.pp.tee.laivahalytin.data.model.NearbyShip
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

class ShipRepositoryKeepMmsisTest {
    private fun ship(mmsi: Long) = NearbyShip(
        mmsi = mmsi,
        name = "",
        destination = null,
        latitude = 0.0,
        longitude = 0.0,
        lastUpdated = Date(0),
        firstSeenTime = Date(0),
        lastSeenTime = Date(0),
        alertTriggered = false
    )

    @Test
    fun returnsFreshMmsisWhenNoSelectedShip() {
        val keep = ShipRepository.keepMmsisAfterFetch(
            freshShips = listOf(ship(1L), ship(2L)),
            selectedMmsi = null
        )
        assertEquals(listOf(1L, 2L), keep)
    }

    @Test
    fun appendsSelectedShipWhenAbsentFromFresh() {
        val keep = ShipRepository.keepMmsisAfterFetch(
            freshShips = listOf(ship(1L), ship(2L)),
            selectedMmsi = 99L
        )
        assertEquals(listOf(1L, 2L, 99L), keep)
    }

    @Test
    fun doesNotDuplicateSelectedShipAlreadyInFresh() {
        val keep = ShipRepository.keepMmsisAfterFetch(
            freshShips = listOf(ship(1L), ship(99L)),
            selectedMmsi = 99L
        )
        assertEquals(listOf(1L, 99L), keep)
    }

    @Test
    fun returnsEmptyWhenNoFreshAndNoSelected() {
        val keep = ShipRepository.keepMmsisAfterFetch(
            freshShips = emptyList(),
            selectedMmsi = null
        )
        assertEquals(emptyList<Long>(), keep)
    }

    @Test
    fun returnsOnlySelectedWhenFreshIsEmpty() {
        val keep = ShipRepository.keepMmsisAfterFetch(
            freshShips = emptyList(),
            selectedMmsi = 42L
        )
        assertEquals(listOf(42L), keep)
    }
}
