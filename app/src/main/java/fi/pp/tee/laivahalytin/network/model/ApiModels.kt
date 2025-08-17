package fi.pp.tee.laivahalytin.network.model

import com.google.gson.annotations.SerializedName

data class ApiPortResponse(
    @SerializedName("dataUpdatedTime") val dataUpdatedTime: String,
    @SerializedName("ssnLocations") val ssnLocations: SsnLocations,
    @SerializedName("portAreas") val portAreas: PortAreas,
    @SerializedName("berths") val berths: Berths
)

data class SsnLocations(
    val type: String,
    val features: List<SsnLocationFeature>,
    @SerializedName("dataUpdatedTime") val dataUpdatedTime: String
)

data class SsnLocationFeature(
    val locode: String,
    val type: String,
    val geometry: PortGeometry?,
    val properties: SsnLocationProperties
)

data class SsnLocationProperties(
    val locode: String,
    @SerializedName("locationName") val locationName: String,
    val country: String
)

data class PortAreas(
    val type: String,
    val features: List<PortAreaFeature>,
    @SerializedName("dataUpdatedTime") val dataUpdatedTime: String
)

data class PortAreaFeature(
    val locode: String,
    val type: String,
    val geometry: PortGeometry?,
    val properties: PortAreaProperties,
    @SerializedName("portAreaCode") val portAreaCode: String
)

data class PortAreaProperties(
    val locode: String,
    @SerializedName("portAreaName") val portAreaName: String
)

data class Berths(
    val berths: List<Berth>,
    @SerializedName("dataUpdatedTime") val dataUpdatedTime: String
)

data class Berth(
    val locode: String,
    @SerializedName("portAreaCode") val portAreaCode: String,
    @SerializedName("berthCode") val berthCode: String,
    @SerializedName("berthName") val berthName: String
)

data class PortGeometry(
    val type: String,
    val coordinates: List<Double>
)

data class ApiPortCallResponse(
    val portCalls: List<ApiPortCall>
)

data class ApiPortCall(
    @SerializedName("portCallId") val portCallId: Long,
    @SerializedName("portToVisit") val portToVisit: String? = null,
    @SerializedName("prevPort") val prevPort: String? = null,
    @SerializedName("nextPort") val nextPort: String? = null,
    @SerializedName("radioCallSign") val radioCallSign: String? = null,
    @SerializedName("radioCallSignType") val radioCallSignType: String? = null,
    @SerializedName("imoLloyds") val imoLloyds: Long? = null,
    @SerializedName("mmsi") val mmsi: Long,
    @SerializedName("domesticTrafficArrival") val domesticTrafficArrival: Boolean? = null,
    @SerializedName("domesticTrafficDeparture") val domesticTrafficDeparture: Boolean? = null,
    @SerializedName("arrivalWithCargo") val arrivalWithCargo: Boolean? = null,
    @SerializedName("notLoading") val notLoading: Boolean? = null,
    @SerializedName("discharge") val discharge: Int? = null, // 1=Unloads all, 2=Unloads part, 3=Does not unload, 4=Ship arriving in ballast
    @SerializedName("vesselName") val vesselName: String,
    @SerializedName("nationality") val nationality: String? = null,
    @SerializedName("agentInfo") val agentInfo: List<ApiAgentInfo>? = null,
    @SerializedName("portAreaDetails") val portAreaDetails: List<ApiPortAreaDetail>? = null,
)

data class ApiAgentInfo(
    @SerializedName("name") val name: String? = null,
    @SerializedName("role") val role: Int? = null,
    @SerializedName("ediNumber") val ediNumber: String? = null,
    @SerializedName("portCallDirection") val portCallDirection: String? = null
)

data class ApiPortAreaDetail(
    @SerializedName("portAreaCode") val portAreaCode: String,
    @SerializedName("portAreaName") val portAreaName: String,
    @SerializedName("eta") val eta: String? = null,
    @SerializedName("etd") val etd: String? = null,
    @SerializedName("ata") val ata: String? = null,
    @SerializedName("atd") val atd: String? = null
)

data class ApiShipLocationResponse(
    val type: String,
    val features: List<ShipFeature>
)

data class ShipFeature(
    val type: String,
    val geometry: ShipGeometry,
    val properties: ShipProperties
)

data class ShipGeometry(
    val type: String,
    val coordinates: List<Double>
)

data class ShipProperties(
    @SerializedName("mmsi") val mmsi: Long,
    @SerializedName("sog") val sog: Double? = null,
    @SerializedName("cog") val cog: Double? = null,
    @SerializedName("navStat") val navStat: Int? = null,
    @SerializedName("rot") val rot: Double? = null,
    @SerializedName("posAcc") val posAcc: Boolean? = null,
    @SerializedName("raim") val raim: Boolean? = null,
    @SerializedName("heading") val heading: Int? = null,
    @SerializedName("timestamp") val timestamp: Long? = null,
    @SerializedName("timestampExternal") val timestampExternal: Long? = null
)

data class ApiShipMetadataResponse(
    val name: String,
    val destination: String,
    val shipType: Int,
    val mmsi: Int,
    val imo: Int,
    val callSign: String,
    val eta: Long,
)
