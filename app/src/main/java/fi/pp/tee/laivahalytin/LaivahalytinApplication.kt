package fi.pp.tee.laivahalytin

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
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
import fi.pp.tee.laivahalytin.data.database.AppDatabase
import fi.pp.tee.laivahalytin.data.model.AppSettings
import fi.pp.tee.laivahalytin.data.repository.PortRepository
import fi.pp.tee.laivahalytin.data.repository.ShipRepository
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
            applicationContext,
            AppDatabase::class.java,
            "laivahalytin_database"
        ).addMigrations(
            AppDatabase.MIGRATION_10_11
        ).fallbackToDestructiveMigration()
            .build()
    }

    // API Service
    val apiService by lazy {
        val logging = HttpLoggingInterceptor { message ->
            Log.d("DigitrafficAPI", message)
        }.apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }

        val okHttpClient = OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                Log.d("DigitrafficAPI", "Making request to: ${request.url}")
                try {
                    val response = chain.proceed(request)
                    Log.d("DigitrafficAPI", "Response code: ${response.code} for ${request.url}")
                    response
                } catch (e: Exception) {
                    Log.e("DigitrafficAPI", "Network error for ${request.url}: ${e.message}", e)
                    throw e
                }
            }
            .build()

        Retrofit.Builder()
            .baseUrl(DIGITRAFFIC_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(DigitrafficApiService::class.java)
    }

    // Repositories
    val portRepository by lazy {
        PortRepository(database.portDao(), apiService)
    }

    val shipRepository by lazy {
        ShipRepository(database.nearbyShipDao(), apiService, database.portCallDao())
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

        // Check for alerts immediately when app starts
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

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val workRequest = PeriodicWorkRequestBuilder<ShipTrackingWorker>(
            15, TimeUnit.MINUTES // Check every 15 minutes (minimum interval for periodic work)
        )
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.LINEAR,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "ship_tracking_work",
            ExistingPeriodicWorkPolicy.KEEP,
            workRequest
        )

        Log.d("LaivahalytinApp", "Ship tracking worker scheduled")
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
