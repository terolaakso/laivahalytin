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
 *
 * Handles two separate polling actions:
 * - ACTION_CHECK_PORT_CALLS: Polls port calls (fixed 30-min interval)
 * - ACTION_CHECK_NEARBY_SHIPS: Polls nearby ships (configurable interval)
 */
class AlertCheckReceiver : BroadcastReceiver() {
    
    companion object {
        private const val TAG = "AlertCheckReceiver"
        const val ACTION_CHECK_PORT_CALLS = "fi.pp.tee.laivahalytin.CHECK_PORT_CALLS"
        const val ACTION_CHECK_NEARBY_SHIPS = "fi.pp.tee.laivahalytin.CHECK_NEARBY_SHIPS"
    }
    
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        Log.i(TAG, "Alarm-triggered action received: $action")
        
        // Use goAsync() to allow background work in receiver
        val pendingResult = goAsync()
        
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as LaivahalytinApplication
                
                // Check if background sync is enabled before proceeding
                val appSettings = app.database.appSettingsDao().getAppSettings()
                if (appSettings?.backgroundSyncEnabled != true) {
                    Log.d(TAG, "Background sync disabled in settings, stopping alarm cycle")
                    return@launch
                }
                
                // Handle the specific polling action
                when (action) {
                    ACTION_CHECK_PORT_CALLS -> {
                        Log.d(TAG, "Processing port calls polling")
                        val result = app.alertService.checkPortCalls()
                        if (result.isSuccess) {
                            Log.d(TAG, "Port calls polling completed successfully")
                        } else {
                            Log.w(TAG, "Port calls polling failed: ${result.exceptionOrNull()?.message}")
                        }
                        // Reschedule port calls polling
                        val scheduler = AlarmManagerScheduler(context)
                        scheduler.schedulePortCallsPolling()
                    }
                    ACTION_CHECK_NEARBY_SHIPS -> {
                        Log.d(TAG, "Processing nearby ships polling")
                        val result = app.alertService.checkLocationBasedAlerts()
                        if (result.isSuccess) {
                            Log.d(TAG, "Nearby ships polling completed successfully")
                        } else {
                            Log.w(TAG, "Nearby ships polling failed: ${result.exceptionOrNull()?.message}")
                        }
                        // Reschedule nearby ships polling with current interval
                        val scheduler = AlarmManagerScheduler(context)
                        val interval = appSettings?.syncIntervalMinutes ?: 15
                        scheduler.scheduleNearbyShipsPolling(interval)
                    }
                    else -> {
                        // Legacy: if no action specified, run the old combined check
                        Log.d(TAG, "No specific action, running legacy combined check")
                        val result = app.alertService.checkAllPortAlerts()
                        if (result.isSuccess) {
                            Log.d(TAG, "Legacy combined check completed successfully")
                        } else {
                            Log.w(TAG, "Legacy combined check failed: ${result.exceptionOrNull()?.message}")
                        }
                        // Schedule both separate checks
                        val scheduler = AlarmManagerScheduler(context)
                        scheduler.scheduleNextAlertCheck()
                    }
                }
                
            } catch (e: Exception) {
                Log.e(TAG, "Error during alarm-triggered action", e)
                
                // Still schedule next checks even if this one failed
                try {
                    val app = context.applicationContext as LaivahalytinApplication
                    val scheduler = AlarmManagerScheduler(context)
                    
                    when (intent.action) {
                        ACTION_CHECK_PORT_CALLS -> {
                            scheduler.schedulePortCallsPolling()
                        }
                        ACTION_CHECK_NEARBY_SHIPS -> {
                            val appSettings = app.database.appSettingsDao().getAppSettings()
                            val interval = appSettings?.syncIntervalMinutes ?: 15
                            scheduler.scheduleNearbyShipsPolling(interval)
                        }
                        else -> {
                            scheduler.scheduleNextAlertCheck()
                        }
                    }
                } catch (scheduleError: Exception) {
                    Log.e(TAG, "Failed to schedule next check", scheduleError)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
