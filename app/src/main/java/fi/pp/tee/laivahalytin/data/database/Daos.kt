package fi.pp.tee.laivahalytin.data.database

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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

    @Query("UPDATE ports SET isSelected = :isSelected WHERE portId = :portId")
    suspend fun updatePortSelection(portId: String, isSelected: Boolean)
}

@Dao
interface PortSettingsDao {
    @Query("SELECT * FROM port_settings WHERE portId = :portId")
    suspend fun getPortSettings(portId: String): PortSettings?

    @Query("SELECT * FROM port_settings")
    fun getAllPortSettingsLive(): LiveData<List<PortSettings>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPortSettings(settings: PortSettings)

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

    /**
     * Fill in a name the AIS feed didn't carry, touching nothing else. A whole-entity update
     * would write back the position from whenever the row was read, undoing any fresher fix a
     * poll stored meanwhile. The blank guard also keeps this a no-op — and so free of any
     * invalidation — once a name is present.
     */
    @Query("UPDATE nearby_ships SET name = :name WHERE mmsi = :mmsi AND TRIM(name) = ''")
    suspend fun setShipNameIfBlank(mmsi: Long, name: String)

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

    @Query("SELECT * FROM port_calls WHERE mmsi = :mmsi ORDER BY estimatedTime DESC")
    suspend fun getPortCallsByMmsi(mmsi: Long): List<PortCall>

    @Query("SELECT * FROM port_calls WHERE imoLloyds = :imo ORDER BY estimatedTime DESC")
    suspend fun getPortCallsByImo(imo: Long): List<PortCall>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPortCalls(portCalls: List<PortCall>)

    @Query("DELETE FROM port_calls WHERE portId = :portId")
    suspend fun deletePortCallsForPort(portId: String)

    /**
     * Swap the stored calls of [portIds] for [portCalls]. One transaction, so neither the Ships
     * tab nor an alert check running at the same time sees the ports without their calls.
     */
    @Transaction
    suspend fun replacePortCalls(portIds: List<String>, portCalls: List<PortCall>) {
        portIds.forEach { deletePortCallsForPort(it) }
        insertPortCalls(portCalls)
    }
}

@Dao
interface AlertHistoryDao {
    @Query("SELECT * FROM alert_history WHERE portCallId = :portCallId AND eventType = :eventType")
    suspend fun getAlertForPortCall(portCallId: String, eventType: String): AlertHistory?

    @Insert
    suspend fun insertAlert(alert: AlertHistory)

    @Query("DELETE FROM alert_history WHERE portId = :portId")
    suspend fun deleteAlertsForPort(portId: String)
}

@Dao
interface AppSettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getAppSettings(): AppSettings?

    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun getAppSettingsLive(): LiveData<AppSettings?>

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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlockedShip(blockedShip: BlockedShip)

    /**
     * Remove a block by MMSI (when [mmsi] > 0) or by IMO (when [imo] > 0). Mirrors
     * [ShipMatching.isBlocked] so a ship blocked under one identity namespace (e.g. a stale
     * port-call MMSI) can be unblocked from a row keyed by the other (e.g. the live AIS MMSI).
     * The `mmsi > 0` guard is essential: `mmsi = 0` is shared by many IMO-only ships, so an
     * unguarded `mmsi = 0` match would wipe every such block at once. `<= 0` never matches.
     */
    @Query("DELETE FROM blocked_ships WHERE (:mmsi > 0 AND mmsi = :mmsi) OR (:imo > 0 AND imo = :imo)")
    suspend fun removeBlockedShipByMmsiOrImo(mmsi: Long, imo: Long)
}
