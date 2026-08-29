package fi.pp.tee.laivahalytin

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import androidx.room.Room
import fi.pp.tee.laivahalytin.data.database.AppDatabase
import fi.pp.tee.laivahalytin.data.model.AppSettings
import fi.pp.tee.laivahalytin.data.repository.PortRepository
import fi.pp.tee.laivahalytin.data.repository.ShipRepository
import fi.pp.tee.laivahalytin.data.storage.FetchTimestamps
import fi.pp.tee.laivahalytin.network.DigitrafficApiService
import fi.pp.tee.laivahalytin.service.AlarmManagerScheduler
import fi.pp.tee.laivahalytin.service.AlertService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class LaivahalytinApplication : Application() {

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "ship_alerts"
        const val NOTIFICATION_CHANNEL_NAME = "Ship Alerts"
        const val DIGITRAFFIC_BASE_URL = "https://meri.digitraffic.fi/"
    }

    // Database
    val database by lazy {
        Room.databaseBuilder(
            applicationContext, AppDatabase::class.java, "laivahalytin_database"
        ).addMigrations(AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8)
            .fallbackToDestructiveMigration(true).build()
    }

    // API Service
    val apiService by lazy {
        val logging = HttpLoggingInterceptor { message ->
            Log.d("DigitrafficAPI", message)
        }.apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }

        val okHttpClient =
            OkHttpClient.Builder().addInterceptor(logging).connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val request = chain.request()
                    Log.d("DigitrafficAPI", "Making request to: ${request.url}")
                    try {
                        val response = chain.proceed(request)
                        Log.d(
                            "DigitrafficAPI",
                            "Response code: ${response.code} for ${request.url}"
                        )
                        response
                    } catch (e: Exception) {
                        Log.e("DigitrafficAPI", "Network error for ${request.url}: ${e.message}", e)
                        throw e
                    }
                }.build()

        Retrofit.Builder().baseUrl(DIGITRAFFIC_BASE_URL).client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create()).build()
            .create(DigitrafficApiService::class.java)
    }

    // Repositories
    val portRepository by lazy {
        PortRepository(
            portDao = database.portDao(),
            apiService = apiService,
            portCallDao = database.portCallDao(),
            fetchTimestamps = FetchTimestamps.of(this)
        )
    }

    val shipRepository: ShipRepository by lazy {
        ShipRepository(
            database.nearbyShipDao(),
            apiService,
            database.portCallDao(),
            database.appSettingsDao(),
            FetchTimestamps.of(this)
        )
    }

    // Alert Service
    val alertService by lazy {
        AlertService(
            context = this,
            portCallDao = database.portCallDao(),
            alertHistoryDao = database.alertHistoryDao(),
            appSettingsDao = database.appSettingsDao(),
            nearbyShipDao = database.nearbyShipDao(),
            portDao = database.portDao(),
            blockedShipDao = database.blockedShipDao(),
            proximityTrackingDao = database.proximityTrackingDao(),
            shipRepository = shipRepository
        )
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        initializeAppSettings()
        scheduleAlarmManagerAlerts()
        checkAlertsImmediately()
    }

    private fun initializeAppSettings() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appSettingsDao = database.appSettingsDao()
                var settings = appSettingsDao.getAppSettings()
                if (settings == null) {
                    // Create default settings if none exist
                    settings = AppSettings()
                    appSettingsDao.insertAppSettings(settings)
                    Log.d("LaivahalytinApp", "Default app settings created")
                } else {
                    Log.d("LaivahalytinApp", "App settings already exist")
                }
            } catch (e: Exception) {
                Log.e("LaivahalytinApp", "Error initializing app settings", e)
            }
        }
    }

    /**
     * Schedule alerts using AlarmManager - the most reliable method for time-critical tasks
     * Only schedules if notifications are enabled
     */
    private fun scheduleAlarmManagerAlerts() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appSettings = database.appSettingsDao().getAppSettings()
                if (appSettings?.notificationsEnabled == true) {
                    Log.d(
                        "LaivahalytinApp",
                        "Notifications enabled, scheduling AlarmManager-based alerts"
                    )
                    val scheduler = AlarmManagerScheduler(this@LaivahalytinApplication)
                    scheduler.scheduleNextAlertCheck()
                } else {
                    Log.d("LaivahalytinApp", "Notifications disabled, not scheduling alarms")
                }
            } catch (e: Exception) {
                Log.e(
                    "LaivahalytinApp",
                    "Error checking notifications setting for alarm scheduling",
                    e
                )
            }
        }
    }

    /**
     * Check if the app might be affected by background restrictions
     */
    fun checkBackgroundRestrictions(): BackgroundStatus {
        val powerManager = getSystemService(POWER_SERVICE) as android.os.PowerManager
        val isIgnoringBatteryOptimizations =
            powerManager.isIgnoringBatteryOptimizations(packageName)

        if (!isIgnoringBatteryOptimizations) {
            return BackgroundStatus.BATTERY_OPTIMIZATION_ENABLED
        }

        // Check if AlarmManager can schedule exact alarms
        val scheduler = AlarmManagerScheduler(this)
        return if (scheduler.canScheduleExactAlarms()) {
            BackgroundStatus.OK
        } else {
            BackgroundStatus.POSSIBLE_RESTRICTIONS
        }
    }

    enum class BackgroundStatus {
        OK,
        BATTERY_OPTIMIZATION_ENABLED,
        POSSIBLE_RESTRICTIONS
    }

    /**
     * Kickstart on app launch: refresh port-call data and run a proximity-alert pass.
     */
    fun checkAlertsImmediately() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Log.d("LaivahalytinApp", "Checking alerts immediately")
                portRepository.refreshPortCalls(force = true)
                alertService.checkLocationBasedAlerts()
            } catch (e: Exception) {
                Log.e("LaivahalytinApp", "Error checking alerts immediately", e)
            }
        }
    }

    /**
     * Refresh port calls for a single port (called when user starts tracking a new port).
     */
    fun refreshPortCallsForPort(portCode: String) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Log.d("LaivahalytinApp", "Refreshing port calls for port: $portCode")
                portRepository.refreshPortCallsForPort(portCode)
            } catch (e: Exception) {
                Log.e("LaivahalytinApp", "Error refreshing port calls for $portCode", e)
            }
        }
    }

    /**
     * Restart alarm manager alerts (useful when notifications are re-enabled)
     */
    fun restartAlarmManagerAlerts() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appSettings = database.appSettingsDao().getAppSettings()
                if (appSettings?.notificationsEnabled == true) {
                    Log.d("LaivahalytinApp", "Restarting AlarmManager-based alerts")
                    val scheduler = AlarmManagerScheduler(this@LaivahalytinApplication)
                    scheduler.scheduleNextAlertCheck()
                } else {
                    Log.d("LaivahalytinApp", "Notifications still disabled, not restarting alarms")
                }
            } catch (e: Exception) {
                Log.e("LaivahalytinApp", "Error restarting alarm manager alerts", e)
            }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            NOTIFICATION_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifications for ship arrivals and departures"
            enableVibration(true)
            setShowBadge(true)
        }

        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(channel)
    }
}
