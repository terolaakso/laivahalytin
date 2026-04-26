package fi.pp.tee.laivahalytin.data.database

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import fi.pp.tee.laivahalytin.data.model.AlertHistory
import fi.pp.tee.laivahalytin.data.model.AppSettings
import fi.pp.tee.laivahalytin.data.model.BlockedShip
import fi.pp.tee.laivahalytin.data.model.NearbyShip
import fi.pp.tee.laivahalytin.data.model.Port
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.model.PortSettings
import fi.pp.tee.laivahalytin.data.model.ProximityTracking

@Database(
    entities = [
        Port::class,
        PortSettings::class,
        AppSettings::class,
        NearbyShip::class,
        PortCall::class,
        AlertHistory::class,
        BlockedShip::class,
        ProximityTracking::class
    ],
    version = 6,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun portDao(): PortDao
    abstract fun portSettingsDao(): PortSettingsDao
    abstract fun appSettingsDao(): AppSettingsDao
    abstract fun nearbyShipDao(): NearbyShipDao
    abstract fun portCallDao(): PortCallDao
    abstract fun alertHistoryDao(): AlertHistoryDao
    abstract fun blockedShipDao(): BlockedShipDao
    abstract fun proximityTrackingDao(): ProximityTrackingDao

    companion object {
    }
}
