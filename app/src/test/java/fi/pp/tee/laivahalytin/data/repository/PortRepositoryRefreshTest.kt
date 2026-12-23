package fi.pp.tee.laivahalytin.data.repository

import androidx.lifecycle.LiveData
import fi.pp.tee.laivahalytin.data.database.PortCallDao
import fi.pp.tee.laivahalytin.data.database.PortDao
import fi.pp.tee.laivahalytin.data.model.Port
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.storage.FetchTimestamps
import fi.pp.tee.laivahalytin.network.DigitrafficApiService
import fi.pp.tee.laivahalytin.network.model.ApiPortAreaDetail
import fi.pp.tee.laivahalytin.network.model.ApiPortCall
import fi.pp.tee.laivahalytin.network.model.ApiPortCallResponse
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.util.Date

class PortRepositoryRefreshTest {

    private val portCallDao = FakePortCallDao()
    private val api = FakeApi()
    private val timestamps = FetchTimestamps.ofMap(mutableMapOf())
    private val repository =
        PortRepository(FakePortDao("FIHEL", "FITKU"), api, portCallDao, timestamps)

    init {
        portCallDao.stored += listOf(storedCall("FIHEL"), storedCall("FITKU"))
    }

    @Test
    fun failedPortKeepsItsCallsWhileOthersAreUpdated() = runBlocking {
        api.eta = { port -> if (port == "FIHEL") httpError() else calls(2) }

        val result = repository.refreshPortCalls(force = true)

        assertTrue(result.isFailure)
        assertEquals(listOf("old_FIHEL", "2_A_arrival"), portCallDao.stored.map { it.id })
        assertFalse(isThrottled())
    }

    @Test
    fun halfFetchedPortCountsAsFailed() = runBlocking {
        api.eta = { calls(1) }
        api.etd = { httpError() }

        assertTrue(repository.refreshPortCalls(force = true).isFailure)
        assertEquals(listOf("old_FIHEL", "old_FITKU"), portCallDao.stored.map { it.id })
    }

    @Test
    fun networkFailureKeepsCallsAndAllowsImmediateRetry() = runBlocking {
        api.eta = { throw IOException("offline") }

        assertTrue(repository.refreshPortCalls(force = false).isFailure)
        assertEquals(listOf("old_FIHEL", "old_FITKU"), portCallDao.stored.map { it.id })
        assertFalse(isThrottled())

        api.eta = { port -> calls(if (port == "FIHEL") 1 else 2) }
        assertTrue(repository.refreshPortCalls(force = false).isSuccess)
        assertEquals(listOf("1_A_arrival", "2_A_arrival"), portCallDao.stored.map { it.id })
        assertTrue(isThrottled())
    }

    @Test
    fun successfulEmptyResponseClearsOldCalls() = runBlocking {
        assertTrue(repository.refreshPortCalls(force = true).isSuccess)
        assertTrue(portCallDao.stored.isEmpty())
        assertTrue(isThrottled())
    }

    @Test
    fun failedFirstFetchOfNewPortLiftsThrottle() = runBlocking {
        timestamps.setLastFetchMs(FetchTimestamps.KEY_PORT_CALLS, System.currentTimeMillis())
        api.eta = { throw IOException("offline") }

        assertTrue(repository.refreshPortCallsForPort("FIHEL").isFailure)
        assertFalse(isThrottled())
    }

    private fun isThrottled(): Boolean =
        !PortRepository.shouldFetch(timestamps, force = false, nowMs = System.currentTimeMillis())

    private fun storedCall(portId: String) = PortCall(
        id = "old_$portId", portId = portId, mmsi = 230000000, shipName = "OLD",
        eventType = "arrival", estimatedTime = Date(), actualTime = null
    )

    private fun calls(id: Long): Response<ApiPortCallResponse> = Response.success(
        ApiPortCallResponse(
            listOf(
                ApiPortCall(
                    portCallId = id, mmsi = 230000000 + id, vesselName = "SHIP $id",
                    portAreaDetails = listOf(ApiPortAreaDetail("A", "Area", eta = "2026-01-01T12:00:00Z"))
                )
            )
        )
    )

    private fun httpError(): Response<ApiPortCallResponse> =
        Response.error(429, "".toResponseBody(null))

    private class FakeApi : DigitrafficApiService {
        var eta: (String) -> Response<ApiPortCallResponse> = { noCalls() }
        var etd: (String) -> Response<ApiPortCallResponse> = { noCalls() }

        private fun noCalls() = Response.success(ApiPortCallResponse(emptyList()))

        override suspend fun getPortCallsByEta(locode: String, etaFrom: String, etaTo: String) = eta(locode)
        override suspend fun getPortCallsByEtd(locode: String, etdFrom: String, etdTo: String) = etd(locode)
        override suspend fun getPorts() = error("unused")
        override suspend fun getShipLocations(
            mmsi: String?, latitude: Double?, longitude: Double?, radiusKm: Double?, from: Long?, to: Long?
        ) = error("unused")
        override suspend fun getShipMetadata(mmsi: String) = error("unused")
    }

    private class FakePortCallDao : PortCallDao {
        val stored = mutableListOf<PortCall>()

        override suspend fun insertPortCalls(portCalls: List<PortCall>) { stored += portCalls }
        override suspend fun deletePortCallsForPort(portId: String) { stored.removeAll { it.portId == portId } }
        override suspend fun getPortCallsByMmsi(mmsi: Long) = stored.filter { it.mmsi == mmsi }
        override suspend fun getPortCallsByImo(imo: Long) = stored.filter { it.imoLloyds == imo }
        override fun getAllPortCalls(): LiveData<List<PortCall>> = error("unused")
    }

    private class FakePortDao(vararg portIds: String) : PortDao {
        private val ports = portIds.map { Port(it, it, "Finland", isSelected = true) }

        override suspend fun getSelectedPortsList() = ports
        override suspend fun getPort(portId: String) = ports.find { it.portId == portId }
        override suspend fun getAllPortsList() = ports
        override fun getAllPorts(): LiveData<List<Port>> = error("unused")
        override fun getPortsByCountry(country: String): LiveData<List<Port>> = error("unused")
        override fun getDistinctCountries(): LiveData<List<String>> = error("unused")
        override fun getSelectedPorts(): LiveData<List<Port>> = error("unused")
        override suspend fun insertPorts(ports: List<Port>) = error("unused")
        override suspend fun updatePortSelection(portId: String, isSelected: Boolean) = error("unused")
    }
}
