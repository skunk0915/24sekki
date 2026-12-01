package net.flowt.sekki24.notification

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import net.flowt.sekki24.R
import net.flowt.sekki24.data.AppLogger
import net.flowt.sekki24.data.CalendarRepository
import net.flowt.sekki24.ui.MainActivity
import java.time.LocalDate
import java.time.ZonedDateTime

object CalendarNotificationManager {
    const val ACTION_CALENDAR_NOTIFY = "net.flowt.sekki24.ACTION_CALENDAR_NOTIFY"
    private const val CHANNEL_ID = "sekki24_calendar_notifications"
    private const val ALARM_REQUEST_CODE = 247210
    private const val NOTIFICATION_ID = 247201

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "二十四節気・七十二候の通知",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "節気・候の変わり目や毎日の暦をお知らせします"
        }
        nm.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun scheduleIfEnabled(context: Context) {
        val settings = NotificationPrefs.load(context)
        if (!settings.enabled) {
            cancelScheduled(context)
            return
        }
        ensureChannel(context)

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val now = ZonedDateTime.now(CalendarRepository.JST_ZONE)
        var target = now.withHour(settings.hour).withMinute(settings.minute).withSecond(0).withNano(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }

        val pendingIntent = buildAlarmPendingIntent(context)
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            target.toInstant().toEpochMilli(),
            pendingIntent
        )
        AppLogger.info(
            context,
            "CalendarNotification",
            "次回通知を予約: $target (頻度=${settings.frequency.key})"
        )
    }

    fun cancelScheduled(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildAlarmPendingIntent(context))
        AppLogger.info(context, "CalendarNotification", "通知スケジュールを解除しました")
    }

    fun handleAlarmTrigger(context: Context) {
        val settings = NotificationPrefs.load(context)
        if (!settings.enabled) {
            AppLogger.info(context, "CalendarNotification", "通知OFFのためスキップ")
            return
        }

        val today = LocalDate.now(CalendarRepository.JST_ZONE)
        val todayIso = today.toString()
        if (NotificationPrefs.getLastNotifiedDate(context) == todayIso) {
            AppLogger.info(context, "CalendarNotification", "本日分は配信済みのためスキップ: $todayIso")
            scheduleIfEnabled(context)
            return
        }

        if (!hasNotificationPermission(context)) {
            AppLogger.warn(context, "CalendarNotification", "通知権限がないため配信できません")
            scheduleIfEnabled(context)
            return
        }

        val repo = runCatching { CalendarRepository.getInstance(context) }.getOrElse { e ->
            AppLogger.error(context, "CalendarNotification", "暦データ読込失敗", e)
            scheduleIfEnabled(context)
            return
        }

        val payload = NotificationPlanner.buildPayloadForDate(repo, today, settings.frequency)
        if (payload == null) {
            AppLogger.info(
                context,
                "CalendarNotification",
                "変更日ではないためスキップ ($todayIso / ${settings.frequency.key})"
            )
            scheduleIfEnabled(context)
            return
        }

        postNotification(context, payload)
        NotificationPrefs.setLastNotifiedDate(context, todayIso)
        scheduleIfEnabled(context)
    }

    fun postNotification(context: Context, payload: NotificationPayload) {
        ensureChannel(context)
        val openIntent = MainActivity.createOpenDetailIntent(
            context,
            payload.targetType,
            payload.targetIndex
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val contentIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_calendar)
            .setContentTitle(payload.title)
            .setContentText(payload.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(payload.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        AppLogger.info(
            context,
            "CalendarNotification",
            "通知を配信: ${payload.title} / ${payload.body} (${payload.targetType.key}:${payload.targetIndex})"
        )
    }

    private fun buildAlarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, CalendarNotificationReceiver::class.java).apply {
            action = ACTION_CALENDAR_NOTIFY
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class CalendarNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == CalendarNotificationManager.ACTION_CALENDAR_NOTIFY) {
            AppLogger.info(context, "CalendarNotificationReceiver", "定時通知アラーム受信")
            CalendarNotificationManager.handleAlarmTrigger(context)
        }
    }
}
