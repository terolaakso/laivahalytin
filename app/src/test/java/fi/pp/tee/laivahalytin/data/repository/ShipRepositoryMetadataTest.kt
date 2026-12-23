package fi.pp.tee.laivahalytin.data.repository

import fi.pp.tee.laivahalytin.data.database.AppSettingsDao
import fi.pp.tee.laivahalytin.data.database.NearbyShipDao
import fi.pp.tee.laivahalytin.data.database.PortCallDao
import fi.pp.tee.laivahalytin.data.model.NearbyShip
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.storage.FetchTimestamps
import fi.pp.tee.laivahalytin.network.DigitrafficApiService
import fi.pp.tee.laivahalytin.network.model.ApiShipLocationResponse
import fi.pp.tee.laivahalytin.network.model.ApiShipMetadataResponse
import fi.pp.tee.laivahalytin.network.model.ShipFeature
import fi.pp.tee.laivahalytin.network.model.ShipGeometry
import fi.pp.tee.laivahalytin.network.model.ShipProperties
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Response
import java.lang.reflect.Proxy

private const val MMSI = 230000001L

class ShipRepositoryMetadataTest {

    private val nearbyShipDao = FakeNearbyShipDao()
    private val api = FakeApi()
    private val repository = ShipRepository(
        nearbyShipDao, api, FakePortCallDao(), FakeAppSettingsDao(),
        FetchTimestamps.ofMap(mutableMapOf())
    )

    @Test
    fun areaFetchKeepsKnownDetailsWhenLookupFails() = runBlocking {
        api.metadata = { found("FINLANDIA", "TALLINN", 9214379) }
        fetchArea()
        api.metadata = { httpError() }
        fetchArea()

        assertDetails("FINLANDIA", "TALLINN", 9214379)
    }

    @Test
    fun singleShipFetchKeepsKnownDetailsWhenLookupFails() = runBlocking {
        api.metadata = { found("FINLANDIA", "TALLINN", 9214379) }
        repository.refreshShipLocationByMmsi(MMSI)
        api.metadata = { httpError() }
        repository.refreshShipLocationByMmsi(MMSI)

        assertDetails("FINLANDIA", "TALLINN", 9214379)
    }

    @Test
    fun successfulLookupReplacesKnownDetails() = runBlocking {
        api.metadata = { found("FINLANDIA", "TALLINN", 9214379) }
        fetchArea()
        api.metadata = { found("NEW NAME", "", 0) }
        fetchArea()

        // A blank destination is an answer; a missing IMO is not, as it never changes.
        assertDetails("NEW NAME", null, 9214379)
    }

    @Test
    fun unknownShipIsStoredWithoutNameWhenLookupFails() = runBlocking {
        api.metadata = { httpError() }
        fetchArea()

        assertDetails("", null, null)
    }

    private suspend fun fetchArea() =
        repository.refreshNearbyShips(60.1, 24.9, radiusKm = 10.0, force = true)

    private fun assertDetails(name: String, destination: String?, imo: Long?) {
        val ship = nearbyShipDao.stored.getValue(MMSI)
        assertEquals(name, ship.name)
        if (destination == null) assertNull(ship.destination) else assertEquals(destination, ship.destination)
        assertEquals(imo, ship.imo)
    }

    private fun found(name: String, destination: String, imo: Long) =
        Response.success(ApiShipMetadataResponse(name, destination, imo))

    private fun httpError(): Response<ApiShipMetadataResponse> =
        Response.error(429, "".toResponseBody(null))

    private class FakeApi : DigitrafficApiService by unused() {
        lateinit var metadata: () -> Response<ApiShipMetadataResponse>

        override suspend fun getShipMetadata(mmsi: String) = metadata()
        override suspend fun getShipLocations(
            mmsi: String?, latitude: Double?, longitude: Double?, radiusKm: Double?, from: Long?, to: Long?
        ) = Response.success(
            ApiShipLocationResponse(
                "FeatureCollection",
                listOf(
                    ShipFeature(
                        "Feature",
                        ShipGeometry("Point", listOf(24.9, 60.1)),
                        ShipProperties(MMSI, sog = 12.0, timestampExternal = 0)
                    )
                )
            )
        )
    }

    private class FakeNearbyShipDao : NearbyShipDao by unused() {
        val stored = mutableMapOf<Long, NearbyShip>()

        override suspend fun getNearbyShip(mmsi: Long) = stored[mmsi]
        override suspend fun insertNearbyShip(ship: NearbyShip) { stored[ship.mmsi] = ship }
        override suspend fun insertNearbyShips(ships: List<NearbyShip>) { ships.forEach { insertNearbyShip(it) } }
        override suspend fun removeShipsNotInList(currentMmsiList: List<Long>) { stored.keys.retainAll(currentMmsiList.toSet()) }
    }

    private class FakePortCallDao : PortCallDao by unused() {
        override suspend fun getPortCallsByMmsi(mmsi: Long) = emptyList<PortCall>()
    }

    private class FakeAppSettingsDao : AppSettingsDao by unused() {
        override suspend fun getSelectedShipMmsi(): Long? = null
    }

    private companion object {
        /** An implementation that fails on every call, so a fake only spells out what it needs. */
        inline fun <reified T> unused(): T = Proxy.newProxyInstance(
            T::class.java.classLoader, arrayOf(T::class.java)
        ) { _, method, _ -> error("Unexpected call: ${method.name}") } as T
    }
}
