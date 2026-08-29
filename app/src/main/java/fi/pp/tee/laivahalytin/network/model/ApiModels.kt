package fi.pp.tee.laivahalytin.network.model

data class ApiPortResponse(
    val ssnLocations: SsnLocations,
)

data class SsnLocations(
    val features: List<SsnLocationFeature>,
)

data class SsnLocationFeature(
    val geometry: SsnLocationGeometry? = null,
    val properties: SsnLocationProperties
)

data class SsnLocationGeometry(
    val type: String,
    val coordinates: List<Double>
)

data class SsnLocationProperties(
    val locode: String,
    val locationName: String,
    val country: String
)

data class ApiPortCallResponse(
    val portCalls: List<ApiPortCall>
)

data class ApiPortCall(
    val portCallId: Long,
    val portToVisit: String? = null,
    val prevPort: String? = null,
    val nextPort: String? = null,
    val mmsi: Long,
    val imoLloyds: Long = 0,
    val vesselName: String,
    val portAreaDetails: List<ApiPortAreaDetail>? = null,
)

data class ApiPortAreaDetail(
    val portAreaCode: String,
    val portAreaName: String,
    val eta: String? = null,
    val etd: String? = null,
    val ata: String? = null,
    val atd: String? = null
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
    val mmsi: Long,
    val sog: Double? = null,
    val timestampExternal: Long? = null
)

data class ApiShipMetadataResponse(
    val name: String,
    val destination: String,
    val imo: Long? = null,
)
