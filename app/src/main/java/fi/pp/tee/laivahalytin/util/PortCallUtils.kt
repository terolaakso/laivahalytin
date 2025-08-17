package fi.pp.tee.laivahalytin.util

import fi.pp.tee.laivahalytin.data.database.PortCallDao
import fi.pp.tee.laivahalytin.data.model.PortCall

object PortCallUtils {

    /**
     * Find the nearest port call to current time by actual time or estimated time
     * @param mmsi The ship's MMSI to find port calls for
     * @param portCallDao DAO to fetch port calls from database
     * @return The nearest port call or null if none found
     */
    suspend fun findNearestPortCallToCurrentTime(mmsi: Long, portCallDao: PortCallDao): PortCall? {
        val portCalls = portCallDao.getPortCallsByMmsi(mmsi)
        return findNearestPortCallFromList(portCalls)
    }

    private fun findNearestPortCallFromList(portCalls: List<PortCall>): PortCall? {
        if (portCalls.isEmpty()) return null

        val currentTime = System.currentTimeMillis()

        return portCalls.minByOrNull { portCall ->
            // Use actual time if available, otherwise estimated time
            val relevantTime = portCall.actualTime ?: portCall.estimatedTime
            if (relevantTime != null) {
                kotlin.math.abs(currentTime - relevantTime.time)
            } else {
                Long.MAX_VALUE // Put port calls without time at the end
            }
        }
    }
}
