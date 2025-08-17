package fi.pp.tee.laivahalytin.service

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.Data
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import kotlinx.coroutines.CancellationException

class ShipTrackingWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    
    companion object {
        private const val TAG = "ShipTrackingWorker"
        private const val KEY_RETRY_COUNT = "retry_count"
        private const val MAX_RETRIES = 3
    }
    
    override suspend fun doWork(): Result {
        val retryCount = inputData.getInt(KEY_RETRY_COUNT, 0)
        val startTime = System.currentTimeMillis()
        Log.i(TAG, "=== STARTING SHIP TRACKING WORK ===")
        Log.i(TAG, "Attempt: ${retryCount + 1}/$MAX_RETRIES")
        Log.i(TAG, "Worker ID: ${id}")
        Log.i(TAG, "Start time: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(startTime))}")
        
        return try {
            val app = applicationContext as LaivahalytinApplication
            Log.d(TAG, "Application context obtained successfully")
            
            // Create alert service with dependencies
            val alertService = AlertService(
                context = applicationContext,
                apiService = app.apiService,
                portSettingsDao = app.database.portSettingsDao(),
                portCallDao = app.database.portCallDao(),
                alertHistoryDao = app.database.alertHistoryDao(),
                appSettingsDao = app.database.appSettingsDao(),
                nearbyShipDao = app.database.nearbyShipDao(),
                portDao = app.database.portDao(),
                blockedShipDao = app.database.blockedShipDao()
            )
            Log.d(TAG, "AlertService created successfully")
            
            // Check alerts for all enabled ports
            Log.d(TAG, "Starting alert check...")
            val result = alertService.checkAllPortAlerts()
            
            val endTime = System.currentTimeMillis()
            val duration = endTime - startTime
            
            if (result.isSuccess) {
                Log.i(TAG, "Ship tracking work completed successfully in ${duration}ms")
                Log.i(TAG, "=== WORK COMPLETED SUCCESSFULLY ===")
                Result.success()
            } else {
                val error = result.exceptionOrNull()
                Log.e(TAG, "Ship tracking work failed after ${duration}ms: ${error?.message}")
                
                // Determine if we should retry based on error type and retry count
                if (retryCount < MAX_RETRIES && shouldRetry(error)) {
                    val outputData = Data.Builder()
                        .putInt(KEY_RETRY_COUNT, retryCount + 1)
                        .build()
                    Log.w(TAG, "Scheduling retry (${retryCount + 1}/$MAX_RETRIES)")
                    Log.i(TAG, "=== WORK SCHEDULED FOR RETRY ===")
                    Result.retry()
                } else {
                    Log.e(TAG, "Max retries reached or non-retryable error, failing")
                    Log.i(TAG, "=== WORK FAILED PERMANENTLY ===")
                    Result.failure()
                }
            }
            
        } catch (e: CancellationException) {
            Log.w(TAG, "Ship tracking work was cancelled")
            Log.i(TAG, "=== WORK CANCELLED ===")
            Result.failure()
        } catch (e: Exception) {
            val endTime = System.currentTimeMillis()
            val duration = endTime - startTime
            Log.e(TAG, "Exception in ship tracking worker after ${duration}ms: ${e.message}", e)
            
            // Determine if we should retry based on error type and retry count
            if (retryCount < MAX_RETRIES && shouldRetry(e)) {
                val outputData = Data.Builder()
                    .putInt(KEY_RETRY_COUNT, retryCount + 1)
                    .build()
                Log.w(TAG, "Scheduling retry after exception (${retryCount + 1}/$MAX_RETRIES)")
                Log.i(TAG, "=== WORK SCHEDULED FOR RETRY AFTER EXCEPTION ===")
                Result.retry()
            } else {
                Log.e(TAG, "Max retries reached or non-retryable exception, failing")
                Log.i(TAG, "=== WORK FAILED PERMANENTLY AFTER EXCEPTION ===")
                Result.failure()
            }
        }
    }
    
    /**
     * Determine if an error is worth retrying
     */
    private fun shouldRetry(error: Throwable?): Boolean {
        return when (error) {
            is java.net.SocketTimeoutException,
            is java.net.UnknownHostException,
            is java.io.IOException -> true // Network-related errors
            is SecurityException -> false // Permission errors - don't retry
            is IllegalStateException -> false // State errors - don't retry
            null -> true // Unknown error - try once more
            else -> true // Default to retry for other exceptions
        }
    }
}