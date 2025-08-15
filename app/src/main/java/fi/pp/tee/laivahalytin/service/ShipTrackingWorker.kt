package fi.pp.tee.laivahalytin.service

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import fi.pp.tee.laivahalytin.LaivahalytinApplication

class ShipTrackingWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    
    companion object {
        private const val TAG = "ShipTrackingWorker"
    }
    
    override suspend fun doWork(): Result {
        Log.d(TAG, "Starting ship tracking work")
        
        return try {
            val app = applicationContext as LaivahalytinApplication
            
            // Create alert service with dependencies
            val alertService = AlertService(
                context = applicationContext,
                apiService = app.apiService,
                portSettingsDao = app.database.portSettingsDao(),
                portCallDao = app.database.portCallDao(),
                alertHistoryDao = app.database.alertHistoryDao(),
                appSettingsDao = app.database.appSettingsDao(),
                shipLocationDao = app.database.shipLocationDao(),
                shipInRadiusDao = app.database.shipInRadiusDao(),
                portDao = app.database.portDao()
            )
            
            // Check alerts for all enabled ports
            val result = alertService.checkAllPortAlerts()
            
            if (result.isSuccess) {
                Log.d(TAG, "Ship tracking work completed successfully")
                Result.success()
            } else {
                Log.e(TAG, "Ship tracking work failed: ${result.exceptionOrNull()?.message}")
                Result.retry()
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Exception in ship tracking worker: ${e.message}", e)
            Result.retry()
        }
    }
}