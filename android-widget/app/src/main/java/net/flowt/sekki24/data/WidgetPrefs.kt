package net.flowt.sekki24.data

import android.content.Context
import android.content.SharedPreferences

/**
 * ウィジェット単位の設定（テーマ・タップ先・季節のことば表示）を管理。
 */
object WidgetPrefs {
    private const val PREF_NAME = "sekki24_widget_prefs"
    private const val KEY_DEFAULT_THEME = "default_theme"
    private const val KEY_DEFAULT_TAP = "default_tap"
    private const val KEY_DEFAULT_SHOW_WORD = "default_show_word"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getDefaultSettings(context: Context): WidgetSettings {
        val p = prefs(context)
        return WidgetSettings(
            theme = WidgetTheme.fromKey(p.getString(KEY_DEFAULT_THEME, WidgetTheme.AUTO.key)),
            tapTargetMode = TapTargetMode.fromKey(p.getString(KEY_DEFAULT_TAP, TapTargetMode.AUTO_PRIORITY.key)),
            showSeasonalWord = p.getBoolean(KEY_DEFAULT_SHOW_WORD, true)
        )
    }

    fun getSettings(context: Context, appWidgetId: Int): WidgetSettings {
        val p = prefs(context)
        val defaults = getDefaultSettings(context)
        val themeKey = p.getString("w_${appWidgetId}_theme", defaults.theme.key)
        val tapKey = p.getString("w_${appWidgetId}_tap", defaults.tapTargetMode.key)
        val showWord = p.getBoolean("w_${appWidgetId}_word", defaults.showSeasonalWord)
        return WidgetSettings(
            theme = WidgetTheme.fromKey(themeKey),
            tapTargetMode = TapTargetMode.fromKey(tapKey),
            showSeasonalWord = showWord
        )
    }

    fun saveSettings(context: Context, appWidgetId: Int, settings: WidgetSettings) {
        prefs(context).edit()
            .putString("w_${appWidgetId}_theme", settings.theme.key)
            .putString("w_${appWidgetId}_tap", settings.tapTargetMode.key)
            .putBoolean("w_${appWidgetId}_word", settings.showSeasonalWord)
            .putString(KEY_DEFAULT_THEME, settings.theme.key)
            .putString(KEY_DEFAULT_TAP, settings.tapTargetMode.key)
            .putBoolean(KEY_DEFAULT_SHOW_WORD, settings.showSeasonalWord)
            .apply()
    }

    fun removeSettings(context: Context, appWidgetId: Int) {
        prefs(context).edit()
            .remove("w_${appWidgetId}_theme")
            .remove("w_${appWidgetId}_tap")
            .remove("w_${appWidgetId}_word")
            .apply()
    }
}
