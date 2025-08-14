package fi.pp.tee.laivahalytin.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.R
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.ui.MainActivity

class NotificationService(private val context: Context) {
    
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    
    fun showShipAlert(portCall: PortCall) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        
        val pendingIntent = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        
        val title = if (portCall.eventType == "arrival") {
            "Ship Arriving"
        } else {
            "Ship Departing"
        }
        
        // Format the estimated time for display
        val timeStr = portCall.estimatedTime?.let { time ->
            val formatter = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault())
            formatter.format(time)
        } ?: "Unknown time"
        
        val portAreaInfo = portCall.portAreaName?.let { " at $it" } ?: ""
        
        val content = "${portCall.shipName} is ${portCall.eventType.lowercase()} ${portCall.portId}$portAreaInfo at $timeStr"
        
        val bigTextStyle = NotificationCompat.BigTextStyle()
            .bigText(content)
            .setSummaryText("Ship Alert")
        
        val notification = NotificationCompat.Builder(context, LaivahalytinApplication.NOTIFICATION_CHANNEL_ID)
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
