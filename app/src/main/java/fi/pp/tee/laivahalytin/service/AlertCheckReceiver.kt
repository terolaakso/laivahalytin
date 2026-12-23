package fi.pp.tee.laivahalytin.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Runs one poll per alarm firing and re-arms the alarm that woke it. The action carried by the
 * intent selects which of the two chains — port calls or nearby ships — this firing belongs to,
 * so the other one's schedule is left untouched.
 *
 * Also receives BOOT_COMPLETED, since a reboot wipes all pending alarms: both chains are started
 * again, unless alerts are switched off.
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

                // The row may not exist yet: leaving the stopped state (first launch) delivers
                // BOOT_COMPLETED while LaivahalytinApplication is still creating it. Fall back
                // to the defaults, or the alarms it schedules could be cancelled here.
                val appSettings = app.database.appSettingsDao().getAppSettings() ?: AppSettings()
                if (!appSettings.notificationsEnabled) {
                    Log.d(TAG, "Notifications disabled in settings, stopping alarm cycle")
                    cancelNext(scheduler, action)
                    return@launch
                }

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
                    // Boot: the first poll is run by LaivahalytinApplication.onCreate, which the
                    // broadcast triggers by starting the process. Polling here too could race it
                    // into duplicate notifications.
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
