package fi.pp.tee.laivahalytin.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.util.Calendar

/**
 * One-shot exact alarms, re-armed by [AlertCheckReceiver] after each firing. Port calls and
 * nearby ships are scheduled under separate request codes so either chain can be cancelled
 * without disturbing the other.
 */
class AlarmManagerScheduler(private val context: Context) {

    companion object {
        private const val TAG = "AlarmManagerScheduler"
        private const val REQUEST_CODE_PORT_CALLS = 1001
        private const val REQUEST_CODE_NEARBY_SHIPS = 1002
        private const val PORT_CALLS_INTERVAL_MINUTES = 30
        private const val NEARBY_SHIPS_INTERVAL_MINUTES = 5
    }

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun schedulePortCallsPolling() {
        val intent = Intent(context, AlertCheckReceiver::class.java).apply {
            action = AlertCheckReceiver.ACTION_CHECK_PORT_CALLS
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_PORT_CALLS,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextCheckTime = Calendar.getInstance().apply {
            add(Calendar.MINUTE, PORT_CALLS_INTERVAL_MINUTES)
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
                "Scheduled port calls polling for ${
                    java.text.SimpleDateFormat("HH:mm:ss").format(nextCheckTime)
                } ($PORT_CALLS_INTERVAL_MINUTES min interval)"
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot schedule exact alarm, falling back to inexact: ${e.message}")
            alarmManager.set(
                AlarmManager.RTC_WAKEUP,
                nextCheckTime,
                pendingIntent
            )
        }
    }

    fun scheduleNearbyShipsPolling() {
        val intent = Intent(context, AlertCheckReceiver::class.java).apply {
            action = AlertCheckReceiver.ACTION_CHECK_NEARBY_SHIPS
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_NEARBY_SHIPS,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextCheckTime = Calendar.getInstance().apply {
            add(Calendar.MINUTE, NEARBY_SHIPS_INTERVAL_MINUTES)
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
                "Scheduled nearby ships polling for ${
                    java.text.SimpleDateFormat("HH:mm:ss").format(nextCheckTime)
                } ($NEARBY_SHIPS_INTERVAL_MINUTES min interval)"
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot schedule exact alarm, falling back to inexact: ${e.message}")
            alarmManager.set(
                AlarmManager.RTC_WAKEUP,
                nextCheckTime,
                pendingIntent
            )
        }
    }

    fun scheduleNextAlertCheck() {
        schedulePortCallsPolling()
        scheduleNearbyShipsPolling()
    }

    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun cancelAlertChecks() {
        cancelPortCallsPolling()
        cancelNearbyShipsPolling()
    }

    fun cancelPortCallsPolling() {
        val intent = Intent(context, AlertCheckReceiver::class.java).apply {
            action = AlertCheckReceiver.ACTION_CHECK_PORT_CALLS
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_PORT_CALLS,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
        Log.d(TAG, "Cancelled port calls polling")
    }

    fun cancelNearbyShipsPolling() {
        val intent = Intent(context, AlertCheckReceiver::class.java).apply {
            action = AlertCheckReceiver.ACTION_CHECK_NEARBY_SHIPS
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_NEARBY_SHIPS,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
        Log.d(TAG, "Cancelled nearby ships polling")
    }
}
