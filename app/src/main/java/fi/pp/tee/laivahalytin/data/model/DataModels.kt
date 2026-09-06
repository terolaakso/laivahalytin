package fi.pp.tee.laivahalytin.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

@Entity(
    tableName = "ports",
    indices = [Index(value = ["isSelected"])]
)
data class Port(
    @PrimaryKey val portId: String,
    val name: String,
    val country: String,
    val isSelected: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null
)

@Entity(
    tableName = "port_settings",
    indices = [Index(value = ["portId"])]
)
data class PortSettings(
    @PrimaryKey val portId: String,
    val arrivalTimeOffsetHours: Int = 0,
    val arrivalTimeOffsetMinutes: Int = 0,
    val departureTimeOffsetHours: Int = 0,
    val departureTimeOffsetMinutes: Int = 0
)

@Entity(tableName = "app_settings")
data class AppSettings(
    @PrimaryKey val id: Int = 1, // Single row table
    val notificationsEnabled: Boolean = true,
    val alertDistanceKm: Double = 10.0,
    val useShipAsLocation: Boolean = false,
    val selectedShipMmsi: Long? = null
)

/**
 * Ships from the most recent AIS area fetch. Pruned to that fetch's results on every refresh,
 * so a row's presence means "in radius now", not "seen at some point".
 */
@Entity(
    tableName = "nearby_ships",
    indices = [
        Index(value = ["mmsi"], unique = true),
        Index(value = ["lastSeenTime"])
    ]
)
data class NearbyShip(
    @PrimaryKey val mmsi: Long,
    val name: String,
    val destination: String? = null,
    val shipType: Int? = null,
    val imo: Long? = null,
    val latitude: Double,
    val longitude: Double,
    val lastUpdated: Date,
    val firstSeenTime: Date,
    val lastSeenTime: Date
)

@Entity(tableName = "proximity_tracking")
data class ProximityTracking(
    @PrimaryKey val mmsi: Long,
    val lastSeenInRadiusAt: Date
)

@Entity(
    tableName = "port_calls",
    indices = [
        Index(value = ["portId"]),
        Index(value = ["mmsi"]),
        Index(value = ["portId", "estimatedTime"])
    ]
)
data class PortCall(
    @PrimaryKey val id: String,
    val portId: String,
    val mmsi: Long,
    val imoLloyds: Long = 0,
    val shipName: String,
    val eventType: String, // "arrival", "departure" or "proximity"
    val estimatedTime: Date?,
    val actualTime: Date?,
    val prevPort: String? = null, // Previous port ID for arriving ships
    val nextPort: String? = null  // Next port ID for departing ships
)

@Entity(
    tableName = "alert_history",
    indices = [
        Index(value = ["alertTime"]),
        Index(value = ["portCallId", "eventType"]),
        Index(value = ["mmsi", "eventType", "alertTime"])
    ]
)
data class AlertHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val portCallId: String,
    val mmsi: Long,
    val portId: String,
    val eventType: String,
    val alertTime: Date,
    val acknowledged: Boolean = false,
    val estimatedTimeWhenAlerted: Date?
)

/**
 * A row in the Ships tab. [alertTime] is the display-only offset applied to the event time by
 * ShipsViewModel — it labels and sorts the row and never triggers a notification.
 * The prev/next port fields are populated per event type: prev for arrivals, next for departures.
 */
data class AlertDisplayItem(
    val id: String,
    val mmsi: Long,
    val imo: Long = 0,
    val shipName: String,
    val portId: String,
    val portName: String,
    val portCountry: String? = null,
    val eventType: String, // "arrival" or "departure"
    val alertTime: Date?,
    val estimatedEventTime: Date?,
    val actualEventTime: Date?,
    val isBlocked: Boolean = false,
    val prevPortId: String? = null,
    val prevPortName: String? = null,
    val prevPortCountry: String? = null,
    val nextPortId: String? = null,
    val nextPortName: String? = null,
    val nextPortCountry: String? = null,
    val isNextAlert: Boolean = false // The soonest future alert at the moment the list was emitted
)

/**
 * A block is keyed by a surrogate id, not by MMSI: port calls report mmsi 0 for IMO-only ships,
 * so several distinct ships share that value and each still needs its own row.
 */
@Entity(
    tableName = "blocked_ships",
    indices = [
        Index(value = ["mmsi"]),
        Index(value = ["imo"])
    ]
)
data class BlockedShip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mmsi: Long,
    val shipName: String,
    val blockedAt: Date,
    val imo: Long? = null
)

/**
 * A row in the Nearby tab. The port-call fields are null for ships with no matching port call;
 * [destination] is the raw AIS string those rows fall back to.
 */
data class NearbyShipItem(
    val mmsi: Long,
    val imo: Long = 0,
    val name: String, // Ship name if available, otherwise "Alus {MMSI}"
    val distance: Double, // Kilometres from the reference position this list was sorted against
    val latitude: Double,
    val longitude: Double,
    val lastUpdated: Date,
    val isBlocked: Boolean = false,
    val portCallId: String? = null,
    val currentPortName: String? = null,
    val currentPortCountry: String? = null,
    val eventType: String? = null, // "arrival" or "departure"
    val prevPortName: String? = null,
    val prevPortCountry: String? = null,
    val nextPortName: String? = null,
    val nextPortCountry: String? = null,
    val destination: String? = null
)
