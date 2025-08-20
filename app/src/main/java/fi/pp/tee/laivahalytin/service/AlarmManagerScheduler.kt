package fi.pp.tee.laivahalytin.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.util.Calendar

/**
 * Uses AlarmManager for more reliable background execution,
 * similar to how alarm clock apps work
 */
class AlarmManagerScheduler(private val context: Context) {

    companion object {
        private const val TAG = "AlarmManagerScheduler"
        private const val REQUEST_CODE_ALERT_CHECK = 1001
        private const val CHECK_INTERVAL_MINUTES = 15
    }

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    /**
     * Schedule the next alert check using AlarmManager
     * This bypasses most Android background restrictions
     */
    fun scheduleNextAlertCheck() {
        val intent = Intent(context, AlertCheckReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_ALERT_CHECK,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextCheckTime = Calendar.getInstance().apply {
            add(Calendar.MINUTE, CHECK_INTERVAL_MINUTES)
        }.timeInMillis

        try {
            // setExactAndAllowWhileIdle bypasses doze mode and app standby
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextCheckTime,
                pendingIntent
            )
            Log.d(
                TAG,
                "Scheduled exact alarm for ${
                    java.text.SimpleDateFormat("HH:mm:ss").format(nextCheckTime)
                }"
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot schedule exact alarm, falling back to inexact: ${e.message}")
            // Fallback to inexact alarm if exact alarms are restricted
            alarmManager.set(
                AlarmManager.RTC_WAKEUP,
                nextCheckTime,
                pendingIntent
            )
        }
    }

    /**
     * Check if we can schedule exact alarms (Android 12+)
     */
    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    /**
     * Cancel any existing scheduled alert checks
     */
    fun cancelAlertChecks() {
        val intent = Intent(context, AlertCheckReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_ALERT_CHECK,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        alarmManager.cancel(pendingIntent)
        Log.d(TAG, "Cancelled scheduled alert checks")
    }
}
