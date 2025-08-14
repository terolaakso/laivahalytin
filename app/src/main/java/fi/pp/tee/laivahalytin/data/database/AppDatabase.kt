package fi.pp.tee.laivahalytin.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import fi.pp.tee.laivahalytin.data.model.AlertHistory
import fi.pp.tee.laivahalytin.data.model.AppSettings
import fi.pp.tee.laivahalytin.data.model.Port
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.data.model.PortSettings
import fi.pp.tee.laivahalytin.data.model.ShipLocation

@Database(
    entities = [
        Port::class,
        PortSettings::class,
        AppSettings::class,
        ShipLocation::class,
        PortCall::class,
        AlertHistory::class
    ],
    version = 6,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun portDao(): PortDao
    abstract fun portSettingsDao(): PortSettingsDao
    abstract fun appSettingsDao(): AppSettingsDao
    abstract fun shipLocationDao(): ShipLocationDao
    abstract fun portCallDao(): PortCallDao
    abstract fun alertHistoryDao(): AlertHistoryDao

    companion object {
        // Add migrations here
    }
}
