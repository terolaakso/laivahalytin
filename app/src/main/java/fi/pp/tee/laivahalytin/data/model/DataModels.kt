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
    val latitude: Double?,
    val longitude: Double?,
    val isSelected: Boolean = false
)

@Entity(tableName = "port_settings")
data class PortSettings(
    @PrimaryKey val portId: String,
    val arrivalAlertEnabled: Boolean = true,
    val departureAlertEnabled: Boolean = true,
    val arrivalTimeOffsetHours: Int = 1,
    val arrivalTimeOffsetMinutes: Int = 0,
    val departureTimeOffsetHours: Int = 0,
    val departureTimeOffsetMinutes: Int = -30 // 30 minutes before departure
)

@Entity(tableName = "app_settings")
data class AppSettings(
    @PrimaryKey val id: Int = 1, // Single row table
    val notificationsEnabled: Boolean = true,
    val backgroundSyncEnabled: Boolean = true,
    val syncIntervalMinutes: Int = 15,
    val alertDistanceKm: Double = 10.0
)

@Entity(tableName = "ships")
data class ShipLocation(
    @PrimaryKey val mmsi: Long,
    val name: String,
    val shipType: Int? = null,
    val lastUpdated: Date,
    val latitude: Double,
    val longitude: Double,
)

@Entity(
    tableName = "port_calls",
    indices = [
        Index(value = ["portId"]),
        Index(value = ["estimatedTime"]),
        Index(value = ["portId", "estimatedTime"])
    ]
)
data class PortCall(
    @PrimaryKey val id: String,
    val portId: String,
    val mmsi: Long,
    val shipName: String,
    val eventType: String, // "arrival", "departure" or "proximity"
    val estimatedTime: Date?,
    val actualTime: Date?,
    val portAreaCode: String? = null,
    val portAreaName: String? = null
)

@Entity(
    tableName = "alert_history",
    indices = [
        Index(value = ["alertTime"]),
        Index(value = ["portCallId", "eventType"])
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
 * Entity to track ships currently within alert radius to prevent duplicate alerts
 */
@Entity(
    tableName = "ships_in_radius",
    indices = [
        Index(value = ["mmsi"], unique = true)
    ]
)
data class ShipInRadius(
    @PrimaryKey val mmsi: Long,
    val firstSeenTime: Date,
    val lastSeenTime: Date,
    val alertTriggered: Boolean = false
)

/**
 * UI model for displaying alerts in the alerts list
 * Can represent both past alerts and future potential alerts
 */
data class AlertDisplayItem(
    val id: String, // AlertHistory.id for past alerts, PortCall.id for future alerts  
    val mmsi: Long,
    val shipName: String,
    val portId: String,
    val portName: String,
    val eventType: String, // "arrival" or "departure"
    val alertTime: Date?, // When alert was/will be triggered (null for future alerts)
    val estimatedEventTime: Date?, // When ship arrival/departure is estimated
    val actualEventTime: Date?, // When ship actually arrived/departed (if known)
)
