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
import kotlinx.coroutines.runBlocking
import java.util.Locale

class NotificationService(
    private val context: Context,
    private val portDao: PortDao,
    private val appSettingsDao: AppSettingsDao
) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /**
     * Resolve port name from port ID, falling back to port ID if not found
     */
    private fun resolvePortName(portId: String): String {
        return try {
            runBlocking {
                val port = portDao.getPort(portId)
                port?.name ?: portId
            }
        } catch (e: Exception) {
            Log.w("NotificationService", "Failed to resolve port name for $portId: ${e.message}")
            portId
        }
    }

    fun showShipAlert(portCall: PortCall, distanceKm: Double?) {
        // Check if notifications are enabled in app settings
        val appSettings = runBlocking { appSettingsDao.getAppSettings() }
        if (appSettings?.notificationsEnabled != true) {
            Log.d("NotificationService", "Notifications disabled in settings, skipping notification")
            return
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
                .setVibrate(longArrayOf(0, 300, 200, 300)) // Vibration pattern
                .build()

        notificationManager.notify(portCall.id.hashCode(), notification)
    }
}
