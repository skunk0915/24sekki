package net.flowt.sekki24.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import net.flowt.sekki24.data.AppLogger
import net.flowt.sekki24.data.CalendarRepository
import net.flowt.sekki24.notification.CalendarNotificationManager
import java.time.ZonedDateTime

object WidgetScheduler {
    const val ACTION_MIDNIGHT_UPDATE = "net.flowt.sekki24.ACTION_MIDNIGHT_UPDATE"
    private const val REQUEST_CODE = 247200

    fun scheduleNextMidnightUpdate(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val now = ZonedDateTime.now(CalendarRepository.JST_ZONE)
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(CalendarRepository.JST_ZONE).plusSeconds(5)
        val triggerAtMillis = nextMidnight.toInstant().toEpochMilli()

        val intent = Intent(context, DateChangeReceiver::class.java).apply {
            action = ACTION_MIDNIGHT_UPDATE
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC, triggerAtMillis, pendingIntent)
        AppLogger.info(context, "WidgetScheduler", "次回0時自動更新を予約: $nextMidnight")
    }
}

class DateChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        AppLogger.info(context, "DateChangeReceiver", "受信: $action")
        WidgetUpdater.updateAllWidgets(context, reason = action)
        WidgetScheduler.scheduleNextMidnightUpdate(context)
        CalendarNotificationManager.scheduleIfEnabled(context)
    }
}
