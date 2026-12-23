package fi.pp.tee.laivahalytin.util

import fi.pp.tee.laivahalytin.data.model.PortCall
import kotlin.math.abs

/** Pure ship-identity matching helpers. `imo <= 0` never matches. */
object ShipMatching {

    /**
     * Choose the nearest-in-time port call. Prefers MMSI matches; falls back to
     * IMO matches only when there are no MMSI matches and [imo] is a real (> 0) IMO.
     */
    fun findNearestPortCall(
        byMmsi: List<PortCall>,
        byImo: List<PortCall>,
        imo: Long,
        nowMs: Long
    ): PortCall? {
        val candidates = when {
            byMmsi.isNotEmpty() -> byMmsi
            imo > 0 -> byImo
            else -> emptyList()
        }
        return candidates.minByOrNull { portCall ->
            val relevantTime = portCall.actualTime ?: portCall.estimatedTime
            if (relevantTime != null) abs(nowMs - relevantTime.time) else Long.MAX_VALUE
        }
    }

    /**
     * A ship is blocked if its MMSI (> 0) is blocked, or its IMO (> 0) is blocked.
     * Works across the AIS / port-call namespaces where MMSI may be 0 or stale.
     * Both `mmsi <= 0` and `imo <= 0` mean "no identity in that namespace" and never
     * match.
     */
    fun isBlocked(
        mmsi: Long,
        imo: Long,
        blockedMmsis: Set<Long>,
        blockedImos: Set<Long>
    ): Boolean =
        // Without the > 0 guards, blocking a single mmsi-0 (or imo-0) ship would block all of them.
        (mmsi > 0 && blockedMmsis.contains(mmsi)) || (imo > 0 && blockedImos.contains(imo))
}
