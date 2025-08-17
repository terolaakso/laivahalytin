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

@Database(
    entities = [
        Port::class,
        PortSettings::class,
        AppSettings::class,
        NearbyShip::class,
        PortCall::class,
        AlertHistory::class,
        BlockedShip::class
    ],
    version = 11,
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

    companion object {
        // Migration from version 10 to 11 - adding prevPort and nextPort to PortCall table
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE port_calls ADD COLUMN prevPort TEXT")
                database.execSQL("ALTER TABLE port_calls ADD COLUMN nextPort TEXT")
            }
        }
    }
}
