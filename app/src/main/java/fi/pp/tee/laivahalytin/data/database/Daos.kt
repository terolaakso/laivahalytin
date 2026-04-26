package fi.pp.tee.laivahalytin.data.database

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import fi.pp.tee.laivahalytin.data.model.AlertHistory
import fi.pp.tee.laivahalytin.data.model.AppSettings
import fi.pp.tee.laivahalytin.data.model.BlockedShip
import fi.pp.tee.laivahalytin.data.model.NearbyShip
import fi.pp.tee.laivahalytin.data.model.Port
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.model.PortSettings
import fi.pp.tee.laivahalytin.data.model.ProximityTracking
import java.util.Date

@Dao
interface PortDao {
    @Query("SELECT * FROM ports ORDER BY name")
    fun getAllPorts(): LiveData<List<Port>>

    @Query("SELECT * FROM ports ORDER BY name")
    suspend fun getAllPortsList(): List<Port>

    @Query("SELECT * FROM ports WHERE country = :country ORDER BY name")
    fun getPortsByCountry(country: String): LiveData<List<Port>>

    @Query("SELECT DISTINCT country FROM ports ORDER BY country")
    fun getDistinctCountries(): LiveData<List<String>>

    @Query("SELECT * FROM ports WHERE isSelected = 1 ORDER BY name")
    fun getSelectedPorts(): LiveData<List<Port>>

    @Query("SELECT * FROM ports WHERE isSelected = 1 ORDER BY name")
    suspend fun getSelectedPortsList(): List<Port>

    @Query("SELECT * FROM ports WHERE portId = :portId")
    suspend fun getPort(portId: String): Port?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPorts(ports: List<Port>)

    @Update
    suspend fun updatePort(port: Port)

    @Query("UPDATE ports SET isSelected = :isSelected WHERE portId = :portId")
    suspend fun updatePortSelection(portId: String, isSelected: Boolean)
}

@Dao
interface PortSettingsDao {
    @Query("SELECT * FROM port_settings WHERE portId = :portId")
    suspend fun getPortSettings(portId: String): PortSettings?

    @Query("SELECT * FROM port_settings WHERE portId = :portId")
    fun getPortSettingsLive(portId: String): LiveData<PortSettings?>

    @Query("SELECT * FROM port_settings")
    suspend fun getAllPortSettings(): List<PortSettings>

    @Query("SELECT * FROM port_settings")
    fun getAllPortSettingsLive(): LiveData<List<PortSettings>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPortSettings(settings: PortSettings)

    @Update
    suspend fun updatePortSettings(settings: PortSettings)

    @Delete
    suspend fun deletePortSettings(settings: PortSettings)
}

@Dao
interface NearbyShipDao {
    @Query("SELECT * FROM nearby_ships ORDER BY lastSeenTime DESC")
    fun getAllNearbyShips(): LiveData<List<NearbyShip>>

    @Query("SELECT * FROM nearby_ships ORDER BY lastSeenTime DESC")
    suspend fun getAllNearbyShipsList(): List<NearbyShip>

    @Query("SELECT * FROM nearby_ships WHERE mmsi = :mmsi")
    suspend fun getNearbyShip(mmsi: Long): NearbyShip?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNearbyShip(ship: NearbyShip)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNearbyShips(ships: List<NearbyShip>)

    @Update
    suspend fun updateNearbyShip(ship: NearbyShip)

    @Query("DELETE FROM nearby_ships WHERE mmsi = :mmsi")
    suspend fun removeNearbyShip(mmsi: Long)

    @Query("DELETE FROM nearby_ships WHERE mmsi NOT IN (:currentMmsiList)")
    suspend fun removeShipsNotInList(currentMmsiList: List<Long>)

    @Query("DELETE FROM nearby_ships")
    suspend fun clearAllNearbyShips()
}

@Dao
interface ProximityTrackingDao {
    @Query("SELECT * FROM proximity_tracking WHERE mmsi = :mmsi")
    suspend fun getTracking(mmsi: Long): ProximityTracking?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracking(tracking: ProximityTracking)

    @Query("DELETE FROM proximity_tracking WHERE lastSeenInRadiusAt < :cutoff")
    suspend fun deleteStaleTracking(cutoff: Date)
}

@Dao
interface PortCallDao {
    @Query("SELECT * FROM port_calls ORDER BY estimatedTime DESC")
    fun getAllPortCalls(): LiveData<List<PortCall>>

    @Query("SELECT * FROM port_calls WHERE portId = :portId ORDER BY estimatedTime DESC")
    fun getPortCallsForPort(portId: String): LiveData<List<PortCall>>

    @Query("SELECT * FROM port_calls WHERE mmsi = :mmsi ORDER BY estimatedTime DESC")
    suspend fun getPortCallsForShip(mmsi: Long): List<PortCall>

    @Query("SELECT * FROM port_calls WHERE mmsi = :mmsi ORDER BY estimatedTime DESC")
    suspend fun getPortCallsByMmsi(mmsi: Long): List<PortCall>

    @Query("SELECT * FROM port_calls WHERE id = :id")
    suspend fun getPortCall(id: String): PortCall?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPortCalls(portCalls: List<PortCall>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPortCall(portCall: PortCall)

    @Query("DELETE FROM port_calls WHERE portId = :portId")
    suspend fun deletePortCallsForPort(portId: String)
}

@Dao
interface AlertHistoryDao {
    @Query("SELECT * FROM alert_history ORDER BY alertTime DESC")
    fun getAllAlerts(): LiveData<List<AlertHistory>>

    @Query("SELECT * FROM alert_history WHERE alertTime >= :fromTime AND alertTime <= :toTime ORDER BY alertTime ASC")
    fun getAlertsInRange(fromTime: Date, toTime: Date): LiveData<List<AlertHistory>>

    @Query("SELECT * FROM alert_history WHERE portCallId = :portCallId AND eventType = :eventType")
    suspend fun getAlertForPortCall(portCallId: String, eventType: String): AlertHistory?

    @Query("SELECT * FROM alert_history WHERE mmsi = :mmsi AND eventType = :eventType AND alertTime >= :fromTime ORDER BY alertTime DESC LIMIT 1")
    suspend fun getRecentAlert(mmsi: String, eventType: String, fromTime: Date): AlertHistory?

    @Insert
    suspend fun insertAlert(alert: AlertHistory)

    @Update
    suspend fun updateAlert(alert: AlertHistory)

    @Query("DELETE FROM alert_history WHERE id = :id")
    suspend fun deleteAlert(id: Long)

    @Query("DELETE FROM alert_history WHERE portId = :portId")
    suspend fun deleteAlertsForPort(portId: String)
}

@Dao
interface AppSettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getAppSettings(): AppSettings?

    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun getAppSettingsLive(): LiveData<AppSettings?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun getAppSettingsSyncBlocking(): AppSettings?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAppSettings(settings: AppSettings)

    @Update
    suspend fun updateAppSettings(settings: AppSettings)

    @Query("UPDATE app_settings SET useShipAsLocation = :useShip WHERE id = 1")
    suspend fun setUseShipAsLocation(useShip: Boolean)

    @Query("UPDATE app_settings SET selectedShipMmsi = :mmsi WHERE id = 1")
    suspend fun setSelectedShipMmsi(mmsi: Long?)

    @Query("SELECT selectedShipMmsi FROM app_settings WHERE id = 1")
    suspend fun getSelectedShipMmsi(): Long?
}

@Dao
interface BlockedShipDao {
    @Query("SELECT * FROM blocked_ships ORDER BY blockedAt DESC")
    fun getAllBlockedShips(): LiveData<List<BlockedShip>>

    @Query("SELECT * FROM blocked_ships ORDER BY blockedAt DESC")
    suspend fun getAllBlockedShipsList(): List<BlockedShip>

    @Query("SELECT * FROM blocked_ships WHERE mmsi = :mmsi")
    suspend fun getBlockedShip(mmsi: Long): BlockedShip?

    @Query("SELECT COUNT(*) > 0 FROM blocked_ships WHERE mmsi = :mmsi")
    suspend fun isShipBlocked(mmsi: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlockedShip(blockedShip: BlockedShip)

    @Query("DELETE FROM blocked_ships WHERE mmsi = :mmsi")
    suspend fun removeBlockedShip(mmsi: Long)

    @Query("DELETE FROM blocked_ships")
    suspend fun clearAllBlockedShips()
}
