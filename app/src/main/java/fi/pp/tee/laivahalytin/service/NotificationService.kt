package fi.pp.tee.laivahalytin.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.R
import fi.pp.tee.laivahalytin.data.database.AppSettingsDao
import fi.pp.tee.laivahalytin.data.database.PortDao
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.ui.MainActivity
import java.util.Locale

class NotificationService(
    private val context: Context,
    private val portDao: PortDao,
    private val appSettingsDao: AppSettingsDao
) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** Falls back to the raw LOCODE when the port is not in the local table. */
    private suspend fun resolvePortName(portId: String): String {
        return try {
            val port = portDao.getPort(portId)
            port?.name ?: portId
        } catch (e: Exception) {
            Log.w("NotificationService", "Failed to resolve port name for $portId: ${e.message}")
            portId
        }
    }

    /**
     * Whether a posted alert would be shown. The system drops notifications silently when the
     * permission is missing or the user has turned off the app's notifications or the alert
     * channel.
     */
    private fun canPostAlerts(): Boolean =
        notificationManager.areNotificationsEnabled() &&
                notificationManager
                    .getNotificationChannel(LaivahalytinApplication.NOTIFICATION_CHANNEL_ID)
                    ?.importance != NotificationManager.IMPORTANCE_NONE

    /** @return whether the alert was posted; if not, it must not be recorded as given */
    suspend fun showShipAlert(portCall: PortCall, distanceKm: Double?): Boolean {
        // Last gate before posting: an alarm already in flight can outlive the switch being
        // turned off, so the setting is re-read here rather than trusted from the caller.
        val appSettings = appSettingsDao.getAppSettings()
        if (appSettings?.notificationsEnabled != true) {
            Log.d("NotificationService", "Notifications disabled in settings, skipping notification")
            return false
        }
        if (!canPostAlerts()) {
            Log.w("NotificationService", "Notifications blocked by the system, skipping notification")
            return false
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        val pendingIntent = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val eventString = when (portCall.eventType) {
            "arrival" -> "saapuu"
            "departure" -> "lähtee"
            else -> "lähistöllä"
        }

        val title = "Laiva $eventString"

        val portName = resolvePortName(portCall.portId)

        val distance = if (distanceKm != null) " - Etäisyys sijaintiisi ${
            String.format(
                Locale.getDefault(),
                "%.1f",
                distanceKm
            )
        } km"
        else ""

        val content = "${portCall.shipName} $eventString $portName$distance"

        val bigTextStyle = NotificationCompat.BigTextStyle()
            .bigText(content)
            .setSummaryText("Laivahälytys")

        val notification =
            NotificationCompat.Builder(context, LaivahalytinApplication.NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(content)
                .setStyle(bigTextStyle)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setVibrate(longArrayOf(0, 300, 200, 300))
                .build()

        notificationManager.notify(portCall.id.hashCode(), notification)
        return true
    }
}
