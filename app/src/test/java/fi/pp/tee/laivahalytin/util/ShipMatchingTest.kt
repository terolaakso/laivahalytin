package fi.pp.tee.laivahalytin.util

import fi.pp.tee.laivahalytin.data.model.PortCall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Date

class ShipMatchingTest {
    private fun pc(id: String, mmsi: Long, imo: Long, estMs: Long) = PortCall(
        id = id, portId = "FIXXX", mmsi = mmsi, imoLloyds = imo,
        shipName = "Ship $id", eventType = "arrival",
        estimatedTime = Date(estMs), actualTime = null
    )

    private val now = 1_000_000L

    @Test
    fun prefersMmsiListWhenPresent() {
        val byMmsi = listOf(pc("a", 1, 0, now))
        val byImo = listOf(pc("b", 0, 99, now))
        assertEquals("a", ShipMatching.findNearestPortCall(byMmsi, byImo, 99, now)?.id)
    }

    @Test
    fun fallsBackToImoWhenMmsiEmpty() {
        val byImo = listOf(pc("b", 0, 99, now))
        assertEquals("b", ShipMatching.findNearestPortCall(emptyList(), byImo, 99, now)?.id)
    }

    @Test
    fun zeroImoNeverMatches() {
        val byImo = listOf(pc("b", 0, 0, now))
        assertNull(ShipMatching.findNearestPortCall(emptyList(), byImo, 0, now))
    }

    @Test
    fun picksNearestInTimeFromImoFallback() {
        val byImo = listOf(
            pc("far", 0, 99, now + 100_000),
            pc("near", 0, 99, now + 1_000)
        )
        assertEquals("near", ShipMatching.findNearestPortCall(emptyList(), byImo, 99, now)?.id)
    }

    @Test
    fun blockedByMmsi() {
        val blocked = ShipMatching.isBlocked(
            mmsi = 230703000, imo = 9902419,
            blockedMmsis = setOf(230703000), blockedImos = emptySet()
        )
        assertEquals(true, blocked)
    }

    @Test
    fun blockedByImoWhenMmsiDiffers() {
        // Fjärdvägen: live mmsi differs from the blocked (stale) port-call mmsi,
        // but the IMO matches.
        val blocked = ShipMatching.isBlocked(
            mmsi = 230722000, imo = 8401444,
            blockedMmsis = setOf(276817000), blockedImos = setOf(8401444)
        )
        assertEquals(true, blocked)
    }

    @Test
    fun zeroImoDoesNotOverBlock() {
        val blocked = ShipMatching.isBlocked(
            mmsi = 111, imo = 0,
            blockedMmsis = setOf(222), blockedImos = setOf(0)
        )
        assertEquals(false, blocked)
    }

    @Test
    fun notBlockedWhenNeitherMatches() {
        val blocked = ShipMatching.isBlocked(
            mmsi = 111, imo = 222,
            blockedMmsis = setOf(333), blockedImos = setOf(444)
        )
        assertEquals(false, blocked)
    }

    @Test
    fun zeroMmsiDoesNotOverBlock() {
        // Stolt Redshank: distinct ship that also has port-call mmsi 0. Blocking a
        // *different* mmsi-0 ship puts 0 in the blocked-mmsi set; that must not
        // collapse all mmsi-0 ships into "blocked".
        val blocked = ShipMatching.isBlocked(
            mmsi = 0, imo = 9566746,
            blockedMmsis = setOf(0), blockedImos = setOf(9902419)
        )
        assertEquals(false, blocked)
    }

    @Test
    fun blockedByImoEvenWhenMmsiIsZero() {
        // Finnsirius: port-call mmsi 0, identified only by IMO.
        val blocked = ShipMatching.isBlocked(
            mmsi = 0, imo = 9902419,
            blockedMmsis = setOf(0), blockedImos = setOf(9902419)
        )
        assertEquals(true, blocked)
    }
}
