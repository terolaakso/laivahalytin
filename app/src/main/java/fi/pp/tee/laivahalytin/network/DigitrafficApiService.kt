package fi.pp.tee.laivahalytin.network

import fi.pp.tee.laivahalytin.network.model.ApiPortCallResponse
import fi.pp.tee.laivahalytin.network.model.ApiPortResponse
import fi.pp.tee.laivahalytin.network.model.ApiShipLocationResponse
import fi.pp.tee.laivahalytin.network.model.ApiShipMetadataResponse
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface DigitrafficApiService {

    @GET("api/port-call/v1/ports")
    suspend fun getPorts(): Response<ApiPortResponse>

    @GET("api/port-call/v1/port-calls")
    suspend fun getPortCallsByEta(
        @Query("locode") locode: String,
        @Query("etaFrom") etaFrom: String,
        @Query("etaTo") etaTo: String
    ): Response<ApiPortCallResponse>

    @GET("api/port-call/v1/port-calls")
    suspend fun getPortCallsByEtd(
        @Query("locode") locode: String,
        @Query("etdFrom") etdFrom: String,
        @Query("etdTo") etdTo: String
    ): Response<ApiPortCallResponse>

    @GET("/api/ais/v1/locations")
    suspend fun getShipLocationsByArea(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("radius") radiusKm: Double,
        @Query("from") from: Long,
        @Query("to") to: Long,
    ): Response<ApiShipLocationResponse>

    @GET("/api/ais/v1/vessels/{mmsi}")
    suspend fun getShipMetadata(
        @Path("mmsi") mmsi: String,
    ): Response<ApiShipMetadataResponse>
}
