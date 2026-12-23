package fi.pp.tee.laivahalytin.util

import fi.pp.tee.laivahalytin.data.database.PortCallDao
import fi.pp.tee.laivahalytin.data.model.PortCall

object PortCallUtils {

    /**
     * Find the port call nearest to the current time for a ship, matching by MMSI
     * first and falling back to IMO when MMSI yields nothing. [imo] <= 0 disables
     * the fallback.
     */
    suspend fun findNearestPortCallToCurrentTime(
        mmsi: Long,
        imo: Long,
        portCallDao: PortCallDao
    ): PortCall? {
        val byMmsi = portCallDao.getPortCallsByMmsi(mmsi)
        // Handles port calls with mmsi 0 and stale-after-rename registry entries.
        val byImo = if (byMmsi.isEmpty() && imo > 0) {
            portCallDao.getPortCallsByImo(imo)
        } else {
            emptyList()
        }
        return ShipMatching.findNearestPortCall(byMmsi, byImo, imo, System.currentTimeMillis())
    }
}
