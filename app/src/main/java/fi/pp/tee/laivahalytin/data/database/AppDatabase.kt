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
    version = 8,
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
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE port_calls ADD COLUMN imoLloyds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE nearby_ships ADD COLUMN imo INTEGER")
                db.execSQL("ALTER TABLE blocked_ships ADD COLUMN imo INTEGER")
            }
        }

        // Re-key blocked_ships from PRIMARY KEY(mmsi) to a surrogate auto-id, so multiple
        // IMO-only ships (all sharing port-call mmsi 0) can each be blocked independently.
        // Existing blocks are preserved.
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `blocked_ships_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`mmsi` INTEGER NOT NULL, " +
                        "`shipName` TEXT NOT NULL, " +
                        "`blockedAt` INTEGER NOT NULL, " +
                        "`imo` INTEGER)"
                )
                db.execSQL(
                    "INSERT INTO `blocked_ships_new` (`mmsi`, `shipName`, `blockedAt`, `imo`) " +
                        "SELECT `mmsi`, `shipName`, `blockedAt`, `imo` FROM `blocked_ships`"
                )
                db.execSQL("DROP TABLE `blocked_ships`")
                db.execSQL("ALTER TABLE `blocked_ships_new` RENAME TO `blocked_ships`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_blocked_ships_mmsi` ON `blocked_ships` (`mmsi`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_blocked_ships_imo` ON `blocked_ships` (`imo`)")
            }
        }
    }
}
