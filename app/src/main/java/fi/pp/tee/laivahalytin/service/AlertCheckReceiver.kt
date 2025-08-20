package fi.pp.tee.laivahalytin.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * BroadcastReceiver that handles alarm-triggered alert checks
 * Similar to how alarm clock apps wake up and trigger alarms
 */
class AlertCheckReceiver : BroadcastReceiver() {
    
    companion object {
        private const val TAG = "AlertCheckReceiver"
    }
    
    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "Alarm-triggered alert check received")
        
        // Use goAsync() to allow background work in receiver
        val pendingResult = goAsync()
        
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as LaivahalytinApplication
                
                // Check if background sync is enabled before proceeding
                val appSettings = app.database.appSettingsDao().getAppSettings()
                if (appSettings?.backgroundSyncEnabled != true) {
                    Log.d(TAG, "Background sync disabled in settings, stopping alarm cycle")
                    // Don't schedule next check - alarm cycle will be stopped until background sync is re-enabled
                    return@launch
                }
                
                // Perform the alert check
                val result = app.alertService.checkAllPortAlerts()
                
                if (result.isSuccess) {
                    Log.d(TAG, "Alarm-triggered alert check completed successfully")
                } else {
                    Log.w(TAG, "Alarm-triggered alert check failed: ${result.exceptionOrNull()?.message}")
                }
                
                // Schedule the next check (like alarm clocks do)
                val scheduler = AlarmManagerScheduler(context)
                scheduler.scheduleNextAlertCheck()
                
            } catch (e: Exception) {
                Log.e(TAG, "Error during alarm-triggered alert check", e)
                
                // Still schedule next check even if this one failed
                try {
                    val scheduler = AlarmManagerScheduler(context)
                    scheduler.scheduleNextAlertCheck()
                } catch (scheduleError: Exception) {
                    Log.e(TAG, "Failed to schedule next check", scheduleError)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
