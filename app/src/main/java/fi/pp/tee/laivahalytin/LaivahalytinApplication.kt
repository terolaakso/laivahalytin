package fi.pp.tee.laivahalytin

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.room.Room
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import java.util.concurrent.TimeUnit
import fi.pp.tee.laivahalytin.data.database.AppDatabase
import fi.pp.tee.laivahalytin.data.model.AppSettings
import fi.pp.tee.laivahalytin.data.repository.PortRepository
import fi.pp.tee.laivahalytin.network.DigitrafficApiService
import fi.pp.tee.laivahalytin.service.AlertService
import fi.pp.tee.laivahalytin.service.ShipTrackingWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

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
        ).addMigrations().fallbackToDestructiveMigration().build()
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
        PortRepository(database.portDao(), apiService)
    }

    // Alert Service
    val alertService by lazy {
        AlertService(
            context = this,
            apiService = apiService,
            portSettingsDao = database.portSettingsDao(),
            portCallDao = database.portCallDao(),
            alertHistoryDao = database.alertHistoryDao(),
            appSettingsDao = database.appSettingsDao(),
            nearbyShipDao = database.nearbyShipDao(),
            portDao = database.portDao(),
            blockedShipDao = database.blockedShipDao()
        )
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        initializeAppSettings()
        scheduleShipTracking()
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

    private fun scheduleShipTracking() {
        Log.d("LaivahalytinApp", "Scheduling ship tracking worker")

        // Enhanced constraints for better background reliability
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(false) // Allow execution even with low battery
            .setRequiresCharging(false) // Allow execution when not charging
            .setRequiresDeviceIdle(false) // Allow execution when device is not idle
            .setRequiresStorageNotLow(false) // Allow execution even with low storage
            .build()

        val workRequest = PeriodicWorkRequestBuilder<ShipTrackingWorker>(
            15, TimeUnit.MINUTES // Check every 15 minutes (minimum interval for periodic work)
        ).setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL, // Use exponential backoff for better battery efficiency
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .addTag("ship_tracking") // Add tag for easier management
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "ship_tracking_work", 
            ExistingPeriodicWorkPolicy.KEEP, // Keep existing work to avoid duplicates
            workRequest
        )

        Log.d("LaivahalytinApp", "Ship tracking worker scheduled")
    }

    /**
     * Cancel and reschedule ship tracking worker (useful for settings changes)
     */
    fun rescheduleShipTracking() {
        Log.d("LaivahalytinApp", "Rescheduling ship tracking worker")
        
        // Cancel existing work
        WorkManager.getInstance(this).cancelUniqueWork("ship_tracking_work")
        
        // Schedule new work
        scheduleShipTracking()
    }

    /**
     * Check if ship tracking worker is scheduled and running
     */
    fun isShipTrackingScheduled(): Boolean {
        val workInfos = WorkManager.getInstance(this)
            .getWorkInfosForUniqueWork("ship_tracking_work")
            .get()
        
        return workInfos.any { !it.state.isFinished }
    }

    /**
     * Check if the app might be affected by background restrictions
     */
    fun checkBackgroundRestrictions(): BackgroundStatus {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val powerManager = getSystemService(POWER_SERVICE) as android.os.PowerManager
            val isIgnoringBatteryOptimizations = powerManager.isIgnoringBatteryOptimizations(packageName)
            
            if (!isIgnoringBatteryOptimizations) {
                return BackgroundStatus.BATTERY_OPTIMIZATION_ENABLED
            }
        }
        
        // Check if WorkManager jobs are being throttled
        val workInfos = WorkManager.getInstance(this)
            .getWorkInfosForUniqueWork("ship_tracking_work")
            .get()
            
        val hasFailedRecently = workInfos.any { workInfo ->
            workInfo.state == androidx.work.WorkInfo.State.FAILED ||
            (workInfo.state == androidx.work.WorkInfo.State.ENQUEUED && workInfo.runAttemptCount > 2)
        }
        
        return if (hasFailedRecently) {
            BackgroundStatus.POSSIBLE_RESTRICTIONS
        } else {
            BackgroundStatus.OK
        }
    }

    enum class BackgroundStatus {
        OK,
        BATTERY_OPTIMIZATION_ENABLED,
        POSSIBLE_RESTRICTIONS
    }

    /**
     * Check for alerts immediately without waiting for the scheduled worker
     */
    fun checkAlertsImmediately() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Log.d("LaivahalytinApp", "Checking alerts immediately")
                alertService.checkAllPortAlerts()
            } catch (e: Exception) {
                Log.e("LaivahalytinApp", "Error checking alerts immediately", e)
            }
        }
    }

    /**
     * Check alerts for a specific port immediately (called when user configures new settings)
     */
    fun checkPortAlertsImmediately(portCode: String) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Log.d("LaivahalytinApp", "Checking alerts immediately for port: $portCode")
                alertService.checkPortAlertsByCode(portCode)
            } catch (e: Exception) {
                Log.e("LaivahalytinApp", "Error checking alerts for port $portCode", e)
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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
}
