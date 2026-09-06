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
            val scheduler = AlarmManagerScheduler(context)
            try {
                // Re-arm the chain before doing any work. Polling can outlive the broadcast
                // window (GPS wait plus API calls), and an alarm set only after the work
                // would be lost if the process is killed meanwhile — ending the checks until
                // the app is opened again. Undone below when alerts are switched off.
                scheduleNext(scheduler, action)

                val app = context.applicationContext as LaivahalytinApplication

                // Check if notifications are enabled before proceeding
                val appSettings = app.database.appSettingsDao().getAppSettings()
                if (appSettings?.notificationsEnabled != true) {
                    Log.d(TAG, "Notifications disabled in settings, stopping alarm cycle")
                    cancelNext(scheduler, action)
                    return@launch
                }

                // Handle the specific polling action
                when (action) {
                    ACTION_CHECK_PORT_CALLS -> {
                        Log.d(TAG, "Processing port calls polling")
                        val result = app.portRepository.refreshPortCalls(force = true)
                        if (result.isSuccess) {
                            Log.d(TAG, "Port calls polling completed successfully")
                        } else {
                            Log.w(TAG, "Port calls polling failed: ${result.exceptionOrNull()?.message}")
                        }
                    }
                    ACTION_CHECK_NEARBY_SHIPS -> {
                        Log.d(TAG, "Processing nearby ships polling")
                        val result = app.alertService.checkLocationBasedAlerts()
                        if (result.isSuccess) {
                            Log.d(TAG, "Nearby ships polling completed successfully")
                        } else {
                            Log.w(TAG, "Nearby ships polling failed: ${result.exceptionOrNull()?.message}")
                        }
                    }
                    else -> {
                        Log.d(TAG, "No specific action, both checks rescheduled")
                    }
                }

            } catch (e: Exception) {
                Log.e(TAG, "Error during alarm-triggered action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun scheduleNext(scheduler: AlarmManagerScheduler, action: String?) {
        when (action) {
            ACTION_CHECK_PORT_CALLS -> scheduler.schedulePortCallsPolling()
            ACTION_CHECK_NEARBY_SHIPS -> scheduler.scheduleNearbyShipsPolling()
            else -> scheduler.scheduleNextAlertCheck()
        }
    }

    private fun cancelNext(scheduler: AlarmManagerScheduler, action: String?) {
        when (action) {
            ACTION_CHECK_PORT_CALLS -> scheduler.cancelPortCallsPolling()
            ACTION_CHECK_NEARBY_SHIPS -> scheduler.cancelNearbyShipsPolling()
            else -> scheduler.cancelAlertChecks()
        }
    }
}
