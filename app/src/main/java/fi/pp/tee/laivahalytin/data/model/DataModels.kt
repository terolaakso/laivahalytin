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
 * Entity representing ships currently within the alert radius
 * This table tracks ships that are nearby and includes all relevant ship data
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
 * UI model for displaying alerts in the alerts list
 * Can represent both past alerts and future potential alerts
 */
data class AlertDisplayItem(
    val id: String, // AlertHistory.id for past alerts, PortCall.id for future alerts
    val mmsi: Long,
    val imo: Long = 0,
    val shipName: String,
    val portId: String,
    val portName: String,
    val portCountry: String? = null, // Country of the current port
    val eventType: String, // "arrival" or "departure"
    val alertTime: Date?, // When alert was/will be triggered (null for future alerts)
    val estimatedEventTime: Date?, // When ship arrival/departure is estimated
    val actualEventTime: Date?, // When ship actually arrived/departed (if known)
    val isBlocked: Boolean = false,
    val prevPortId: String? = null, // Previous port ID for arriving ships
    val prevPortName: String? = null, // Previous port name for arriving ships
    val prevPortCountry: String? = null, // Previous port country for arriving ships
    val nextPortId: String? = null, // Next port ID for departing ships
    val nextPortName: String? = null, // Next port name for departing ships
    val nextPortCountry: String? = null, // Next port country for departing ships
    val isNextAlert: Boolean = false // The soonest future alert at the moment the list was emitted
)

/**
 * Entity for tracking blocked ships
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
 * UI model for displaying nearby ships
 */
data class NearbyShipItem(
    val mmsi: Long,
    val imo: Long = 0,
    val name: String, // Ship name if available, otherwise "Alus {MMSI}"
    val distance: Double, // Distance in kilometers
    val latitude: Double,
    val longitude: Double,
    val lastUpdated: Date,
    val isBlocked: Boolean = false,
    // Port call information
    val portCallId: String? = null,
    val currentPortName: String? = null,
    val currentPortCountry: String? = null,
    val eventType: String? = null, // "arrival" or "departure"
    val prevPortName: String? = null,
    val prevPortCountry: String? = null,
    val nextPortName: String? = null,
    val nextPortCountry: String? = null,
    // Ship metadata information (for ships without port calls)
    val destination: String? = null // Ship's destination from metadata
)
