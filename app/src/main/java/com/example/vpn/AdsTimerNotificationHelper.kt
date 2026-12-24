package com.example.vpn

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.Locale

data class TimerNotificationContent(
    val title: String,
    val hoursLeftText: String,
    val clockText: String,
    val summaryText: String,
    val expandedText: String,
)

/**
 * Displays a dedicated silent notification showing remaining VPN time / hours left
 * after watching ads and while the VPN session countdown is active.
 */
object AdsTimerNotificationHelper {
    const val CHANNEL_ID = "atnet_ads_timer"
    const val NOTIFICATION_ID = 2001

    fun formatTimerContent(remainingMillis: Long): TimerNotificationContent {
        val safeMillis = remainingMillis.coerceAtLeast(0L)
        val totalSeconds = safeMillis / 1000L
        val hoursTotal = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        val clockText = String.format(Locale.US, "%02d:%02d:%02d", hoursTotal, minutes, seconds)
        val hoursLeftText = when {
            totalSeconds <= 0L -> "Time expired"
            hoursTotal == 0L -> "Less than 1 hour left"
            hoursTotal == 1L -> "1 hour left"
            else -> "$hoursTotal hours left"
        }
        return TimerNotificationContent(
            title = "VPN Time Remaining",
            hoursLeftText = hoursLeftText,
            clockText = clockText,
            summaryText = "$hoursLeftText ($clockText)",
            expandedText = "Time Left: $clockText\n$hoursLeftText",
        )
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.ads_timer_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.ads_timer_notification_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun buildTimerNotification(
        context: Context,
        remainingMillis: Long,
        isCountingDown: Boolean,
    ): Notification {
        val content = formatTimerContent(remainingMillis)
        val launchIntent = Intent(context, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(content.title)
            .setContentText(content.summaryText)
            .setSubText(content.hoursLeftText)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(content.title)
                    .bigText(content.expandedText),
            )
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(isCountingDown && remainingMillis > 0L)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setLocalOnly(true)
            .apply {
                if (isCountingDown && remainingMillis > 0L && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    setWhen(System.currentTimeMillis() + remainingMillis)
                    setShowWhen(true)
                    setUsesChronometer(true)
                    setChronometerCountDown(true)
                } else {
                    setShowWhen(false)
                    setUsesChronometer(false)
                }
            }
            .build()
    }

    fun showTimerNotification(
        context: Context,
        remainingMillis: Long,
        isCountingDown: Boolean,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        runCatching {
            ensureChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.notify(
                NOTIFICATION_ID,
                buildTimerNotification(context, remainingMillis, isCountingDown),
            )
        }
    }

    fun shouldShowTimerNotification(status: ConnectionStatus): Boolean =
        status == ConnectionStatus.CONNECTING ||
            status == ConnectionStatus.RECONNECTING ||
            status == ConnectionStatus.CONNECTED ||
            status == ConnectionStatus.DISCONNECTING

    fun cancelTimerNotification(context: Context) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(NOTIFICATION_ID)
        }
    }
}
