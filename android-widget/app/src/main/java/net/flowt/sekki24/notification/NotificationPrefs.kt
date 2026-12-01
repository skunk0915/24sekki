package net.flowt.sekki24.notification

import android.content.Context
import android.content.SharedPreferences

enum class NotifyFrequency(val key: String, val label: String) {
    SEKKI_ONLY("sekki-only", "節気・候の変更日のみ"),
    DAILY("daily", "毎日");

    companion object {
        fun fromKey(key: String?): NotifyFrequency =
            entries.find { it.key == key } ?: SEKKI_ONLY
    }
}

data class NotificationSettings(
    val enabled: Boolean = false,
    val hour: Int = 8,
    val minute: Int = 0,
    val frequency: NotifyFrequency = NotifyFrequency.SEKKI_ONLY
) {
    val timeString: String get() = "%02d:%02d".format(hour, minute)
}

object NotificationPrefs {
    private const val PREF_NAME = "sekki24_notification_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HOUR = "hour"
    private const val KEY_MINUTE = "minute"
    private const val KEY_FREQUENCY = "frequency"
    private const val KEY_LAST_NOTIFIED_DATE = "last_notified_date"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): NotificationSettings {
        val p = prefs(context)
        return NotificationSettings(
            enabled = p.getBoolean(KEY_ENABLED, false),
            hour = p.getInt(KEY_HOUR, 8).coerceIn(0, 23),
            minute = p.getInt(KEY_MINUTE, 0).coerceIn(0, 59),
            frequency = NotifyFrequency.fromKey(p.getString(KEY_FREQUENCY, NotifyFrequency.SEKKI_ONLY.key))
        )
    }

    fun save(context: Context, settings: NotificationSettings) {
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putInt(KEY_HOUR, settings.hour.coerceIn(0, 23))
            .putInt(KEY_MINUTE, settings.minute.coerceIn(0, 59))
            .putString(KEY_FREQUENCY, settings.frequency.key)
            .apply()
    }

    fun getLastNotifiedDate(context: Context): String? =
        prefs(context).getString(KEY_LAST_NOTIFIED_DATE, null)

    fun setLastNotifiedDate(context: Context, isoDate: String) {
        prefs(context).edit().putString(KEY_LAST_NOTIFIED_DATE, isoDate).apply()
    }

    fun clearLastNotifiedDate(context: Context) {
        prefs(context).edit().remove(KEY_LAST_NOTIFIED_DATE).apply()
    }
}
