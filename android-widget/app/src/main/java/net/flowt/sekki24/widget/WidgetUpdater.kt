package net.flowt.sekki24.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.flowt.sekki24.R
import net.flowt.sekki24.data.AppLogger
import net.flowt.sekki24.data.CalendarItemType
import net.flowt.sekki24.data.CalendarRepository
import net.flowt.sekki24.data.ImageCache
import net.flowt.sekki24.data.Season
import net.flowt.sekki24.data.TapTargetMode
import net.flowt.sekki24.data.TodayCalendar
import net.flowt.sekki24.data.WidgetPrefs
import net.flowt.sekki24.data.WidgetSettings
import net.flowt.sekki24.data.WidgetTheme
import net.flowt.sekki24.ui.MainActivity
import java.time.DayOfWeek
import java.time.LocalDate

enum class WidgetSizeTier {
    COMPACT,
    STANDARD,
    LARGE
}

object WidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun updateAllWidgets(context: Context, reason: String) {
        val manager = AppWidgetManager.getInstance(context)
        val compactIds = manager.getAppWidgetIds(ComponentName(context, CompactSekkiWidgetProvider::class.java))
        val standardIds = manager.getAppWidgetIds(ComponentName(context, StandardSekkiWidgetProvider::class.java))

        AppLogger.info(
            context,
            "WidgetUpdater",
            "全ウィジェット更新開始 reason=$reason compact=${compactIds.size} standard=${standardIds.size}"
        )

        compactIds.forEach { id ->
            updateWidget(context, manager, id, defaultTier = WidgetSizeTier.COMPACT)
        }
        standardIds.forEach { id ->
            updateWidget(context, manager, id, defaultTier = WidgetSizeTier.STANDARD)
        }
    }

    fun getAllPlacedWidgetIds(context: Context): List<Pair<Int, Boolean>> {
        val manager = AppWidgetManager.getInstance(context)
        val compactIds = manager.getAppWidgetIds(ComponentName(context, CompactSekkiWidgetProvider::class.java))
            .map { it to true }
        val standardIds = manager.getAppWidgetIds(ComponentName(context, StandardSekkiWidgetProvider::class.java))
            .map { it to false }
        return compactIds + standardIds
    }

    fun updateWidget(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        defaultTier: WidgetSizeTier,
        photoStatusOverride: String? = null,
        skipAsyncPhotoFetch: Boolean = false
    ) {
        val settings = WidgetPrefs.getSettings(context, appWidgetId)
        val today = try {
            CalendarRepository.getInstance(context).getTodayCalendar()
        } catch (e: Exception) {
            AppLogger.error(context, "WidgetUpdater", "暦データの読み込みに失敗しました", e)
            val errViews = buildErrorViews(context, appWidgetId, e.message ?: "暦データの読み込みに失敗しました")
            manager.updateAppWidget(appWidgetId, errViews)
            return
        }

        val photoUrl = resolvePhotoUrl(today, settings)
        val cachedPhoto = if (settings.theme == WidgetTheme.PHOTO) {
            ImageCache.getCachedBitmapSync(context, photoUrl, 720, 480)
        } else {
            null
        }

        val statusNote = when {
            photoStatusOverride != null -> photoStatusOverride
            settings.theme == WidgetTheme.PHOTO && cachedPhoto == null -> "季節写真を読み込み中..."
            else -> null
        }

        val options = manager.getAppWidgetOptions(appWidgetId)
        val views = buildResponsiveRemoteViews(
            context = context,
            appWidgetId = appWidgetId,
            today = today,
            settings = settings,
            options = options,
            defaultTier = defaultTier,
            photoBitmap = cachedPhoto,
            statusNote = statusNote
        )
        manager.updateAppWidget(appWidgetId, views)

        if (settings.theme == WidgetTheme.PHOTO && cachedPhoto == null && !skipAsyncPhotoFetch) {
            scope.launch {
                val result = ImageCache.loadBitmap(context, photoUrl, 720, 480)
                if (result.isSuccess) {
                    updateWidget(
                        context = context,
                        manager = manager,
                        appWidgetId = appWidgetId,
                        defaultTier = defaultTier,
                        photoStatusOverride = null,
                        skipAsyncPhotoFetch = true
                    )
                } else {
                    val errMsg = result.exceptionOrNull()?.message ?: "通信エラー"
                    updateWidget(
                        context = context,
                        manager = manager,
                        appWidgetId = appWidgetId,
                        defaultTier = defaultTier,
                        photoStatusOverride = "写真取得失敗: $errMsg",
                        skipAsyncPhotoFetch = true
                    )
                }
            }
        }
    }

    private fun buildResponsiveRemoteViews(
        context: Context,
        appWidgetId: Int,
        today: TodayCalendar,
        settings: WidgetSettings,
        options: Bundle,
        defaultTier: WidgetSizeTier,
        photoBitmap: Bitmap?,
        statusNote: String?
    ): RemoteViews {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val map = mapOf(
                SizeF(180f, 44f) to buildTierViews(
                    context, appWidgetId, today, settings, WidgetSizeTier.COMPACT, photoBitmap, statusNote
                ),
                SizeF(240f, 108f) to buildTierViews(
                    context, appWidgetId, today, settings, WidgetSizeTier.STANDARD, photoBitmap, statusNote
                ),
                SizeF(240f, 178f) to buildTierViews(
                    context, appWidgetId, today, settings, WidgetSizeTier.LARGE, photoBitmap, statusNote
                )
            )
            return RemoteViews(map)
        }

        val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val tier = when {
            minHeightDp <= 0 -> defaultTier
            minHeightDp < 95 -> WidgetSizeTier.COMPACT
            minHeightDp < 165 -> WidgetSizeTier.STANDARD
            else -> WidgetSizeTier.LARGE
        }
        return buildTierViews(context, appWidgetId, today, settings, tier, photoBitmap, statusNote)
    }

    private fun buildTierViews(
        context: Context,
        appWidgetId: Int,
        today: TodayCalendar,
        settings: WidgetSettings,
        tier: WidgetSizeTier,
        photoBitmap: Bitmap?,
        statusNote: String?
    ): RemoteViews {
        val useShadowLayout = settings.theme == WidgetTheme.TRANSPARENT_LIGHT || settings.theme == WidgetTheme.PHOTO
        val layoutId = when (tier) {
            WidgetSizeTier.COMPACT -> if (useShadowLayout) R.layout.widget_compact_shadow else R.layout.widget_compact_card
            WidgetSizeTier.STANDARD -> if (useShadowLayout) R.layout.widget_standard_shadow else R.layout.widget_standard_card
            WidgetSizeTier.LARGE -> if (useShadowLayout) R.layout.widget_large_shadow else R.layout.widget_large_card
        }

        val views = RemoteViews(context.packageName, layoutId)
        val palette = resolvePalette(context, settings.theme)

        // 背景と写真（角丸は widget_root の background outline + clipToOutline で正円にクリップ）
        views.setInt(R.id.widget_root, "setBackgroundResource", palette.backgroundRes)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val shouldClipOutline = settings.theme != WidgetTheme.TRANSPARENT_LIGHT &&
                settings.theme != WidgetTheme.TRANSPARENT_DARK
            views.setBoolean(R.id.widget_root, "setClipToOutline", shouldClipOutline)
        }
        if (settings.theme == WidgetTheme.PHOTO && photoBitmap != null) {
            val scaledPhoto = ImageCache.prepareWidgetPhotoBitmap(photoBitmap, maxEdgePx = 720)
            views.setImageViewBitmap(R.id.widget_bg_photo, scaledPhoto)
            views.setViewVisibility(R.id.widget_bg_photo, View.VISIBLE)
            views.setViewVisibility(R.id.widget_bg_scrim, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.widget_bg_photo, View.GONE)
            views.setViewVisibility(R.id.widget_bg_scrim, View.GONE)
        }

        // 季節バッジ
        val badgeBg = when (today.sekki.season) {
            Season.SPRING -> R.drawable.bg_badge_spring
            Season.SUMMER -> R.drawable.bg_badge_summer
            Season.AUTUMN -> R.drawable.bg_badge_autumn
            Season.WINTER -> R.drawable.bg_badge_winter
        }
        views.setInt(R.id.widget_sekki_badge, "setBackgroundResource", badgeBg)
        views.setTextViewText(R.id.widget_sekki_badge, today.sekki.name)

        // テキスト設定
        val dateText = formatJapaneseDate(today.date, compact = tier == WidgetSizeTier.COMPACT)
        views.setTextViewText(R.id.widget_date, dateText)
        views.setTextColor(R.id.widget_date, palette.mutedText)

        views.setTextViewText(R.id.widget_kou_wamei, today.kou.wamei)
        views.setTextColor(R.id.widget_kou_wamei, palette.primaryText)

        when (tier) {
            WidgetSizeTier.COMPACT -> {
                views.setTextViewText(R.id.widget_sekki_reading, today.sekki.reading)
                views.setTextColor(R.id.widget_sekki_reading, palette.secondaryText)
                views.setTextViewText(
                    R.id.widget_kou_reading,
                    "${today.kou.reading} ・ ${today.kou.periodText}"
                )
                views.setTextColor(R.id.widget_kou_reading, palette.secondaryText)
            }

            WidgetSizeTier.STANDARD -> {
                views.setTextViewText(
                    R.id.widget_sekki_reading,
                    "${today.sekki.reading} ・ ${today.kou.phaseLabel}（${today.kou.periodText}）"
                )
                views.setTextColor(R.id.widget_sekki_reading, palette.secondaryText)

                views.setTextViewText(R.id.widget_kou_reading, today.kou.reading)
                views.setTextColor(R.id.widget_kou_reading, palette.secondaryText)

                views.setTextViewText(R.id.widget_summary, today.kou.firstSentence())
                views.setTextColor(R.id.widget_summary, palette.secondaryText)

                val firstWord = today.relatedWords.firstOrNull()
                if (settings.showSeasonalWord && firstWord != null) {
                    val wordText = if (firstWord.hasDistinctReading) {
                        "季節のことば：${firstWord.term}（${firstWord.reading}）"
                    } else {
                        "季節のことば：${firstWord.term}"
                    }
                    views.setTextViewText(R.id.widget_word_inline, wordText)
                    views.setTextColor(R.id.widget_word_inline, palette.mutedText)
                    views.setViewVisibility(R.id.widget_word_inline, View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.widget_word_inline, View.GONE)
                }
            }

            WidgetSizeTier.LARGE -> {
                views.setTextViewText(
                    R.id.widget_sekki_reading,
                    "${today.sekki.reading} ・ ${today.sekki.periodText}"
                )
                views.setTextColor(R.id.widget_sekki_reading, palette.secondaryText)

                views.setTextViewText(
                    R.id.widget_kou_reading,
                    "${today.kou.reading} ・ ${today.kou.kouName}（${today.kou.periodText}）"
                )
                views.setTextColor(R.id.widget_kou_reading, palette.secondaryText)

                views.setTextViewText(R.id.widget_summary, today.kou.firstSentence())
                views.setTextColor(R.id.widget_summary, palette.secondaryText)

                val firstWord = today.relatedWords.firstOrNull()
                if (settings.showSeasonalWord && firstWord != null) {
                    val wordHeader = if (firstWord.hasDistinctReading) {
                        "季節のことば　${firstWord.term}（${firstWord.reading}）"
                    } else {
                        "季節のことば　${firstWord.term}"
                    }
                    views.setInt(R.id.widget_word_box, "setBackgroundResource", palette.wordBoxBgRes)
                    views.setTextViewText(R.id.widget_word_title, wordHeader)
                    views.setTextColor(R.id.widget_word_title, palette.primaryText)
                    views.setTextViewText(R.id.widget_word_text, firstWord.explanation)
                    views.setTextColor(R.id.widget_word_text, palette.secondaryText)
                    views.setViewVisibility(R.id.widget_word_box, View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.widget_word_box, View.GONE)
                }
            }
        }

        // 状態メッセージ（写真読み込み中・失敗時のみ表示）
        if (!statusNote.isNullOrBlank()) {
            views.setTextViewText(R.id.widget_status_note, statusNote)
            views.setTextColor(R.id.widget_status_note, palette.mutedText)
            views.setViewVisibility(R.id.widget_status_note, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.widget_status_note, View.GONE)
        }

        // タップでアプリ内解説画面を開く
        val (targetType, targetIdx) = resolveTapTarget(today, settings)
        val clickIntent = MainActivity.createOpenDetailIntent(context, targetType, targetIdx).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId * 10 + tier.ordinal,
            clickIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)

        return views
    }

    private fun buildErrorViews(context: Context, appWidgetId: Int, message: String): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_compact_card)
        views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.bg_widget_sumi)
        views.setTextViewText(R.id.widget_sekki_badge, "エラー")
        views.setTextViewText(R.id.widget_sekki_reading, "")
        views.setTextViewText(R.id.widget_kou_wamei, "暦データを表示できません")
        views.setTextColor(R.id.widget_kou_wamei, ContextCompat.getColor(context, R.color.sumi_text_primary))
        views.setTextViewText(R.id.widget_kou_reading, message)
        views.setTextColor(R.id.widget_kou_reading, ContextCompat.getColor(context, R.color.sumi_text_secondary))
        views.setTextViewText(R.id.widget_date, "")

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            appWidgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, pending)
        return views
    }

    fun resolveTapTarget(today: TodayCalendar, settings: WidgetSettings): Pair<CalendarItemType, Int> {
        return when (settings.tapTargetMode) {
            TapTargetMode.KOU -> CalendarItemType.KOU to today.kou.index
            TapTargetMode.SEKKI -> CalendarItemType.SEKKI to today.sekki.index
            TapTargetMode.AUTO_PRIORITY -> {
                if (today.isSekkiFirstDay) {
                    CalendarItemType.SEKKI to today.sekki.index
                } else {
                    CalendarItemType.KOU to today.kou.index
                }
            }
        }
    }

    fun resolvePhotoUrl(today: TodayCalendar, settings: WidgetSettings): String {
        val (type, _) = resolveTapTarget(today, settings)
        return if (type == CalendarItemType.SEKKI) today.sekki.imageUrl else today.kou.imageUrl
    }

    data class WidgetPalette(
        val backgroundRes: Int,
        val wordBoxBgRes: Int,
        val primaryText: Int,
        val secondaryText: Int,
        val mutedText: Int
    )

    fun resolvePalette(context: Context, theme: WidgetTheme): WidgetPalette {
        val effectiveTheme = if (theme == WidgetTheme.AUTO) {
            val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            if (nightMask == Configuration.UI_MODE_NIGHT_YES) WidgetTheme.SUMI else WidgetTheme.WASHI
        } else {
            theme
        }

        return when (effectiveTheme) {
            WidgetTheme.WASHI, WidgetTheme.AUTO -> WidgetPalette(
                backgroundRes = R.drawable.bg_widget_washi,
                wordBoxBgRes = R.drawable.bg_widget_word_washi,
                primaryText = ContextCompat.getColor(context, R.color.washi_text_primary),
                secondaryText = ContextCompat.getColor(context, R.color.washi_text_secondary),
                mutedText = ContextCompat.getColor(context, R.color.washi_text_muted)
            )
            WidgetTheme.SUMI -> WidgetPalette(
                backgroundRes = R.drawable.bg_widget_sumi,
                wordBoxBgRes = R.drawable.bg_widget_word_sumi,
                primaryText = ContextCompat.getColor(context, R.color.sumi_text_primary),
                secondaryText = ContextCompat.getColor(context, R.color.sumi_text_secondary),
                mutedText = ContextCompat.getColor(context, R.color.sumi_text_muted)
            )
            WidgetTheme.TRANSPARENT_LIGHT -> WidgetPalette(
                backgroundRes = R.drawable.bg_widget_transparent,
                wordBoxBgRes = R.drawable.bg_widget_word_overlay,
                primaryText = ContextCompat.getColor(context, R.color.overlay_text_primary),
                secondaryText = ContextCompat.getColor(context, R.color.overlay_text_secondary),
                mutedText = ContextCompat.getColor(context, R.color.overlay_text_muted)
            )
            WidgetTheme.TRANSPARENT_DARK -> WidgetPalette(
                backgroundRes = R.drawable.bg_widget_transparent,
                wordBoxBgRes = R.drawable.bg_widget_word_transparent_dark,
                primaryText = ContextCompat.getColor(context, R.color.washi_text_primary),
                secondaryText = ContextCompat.getColor(context, R.color.washi_text_secondary),
                mutedText = ContextCompat.getColor(context, R.color.washi_text_muted)
            )
            WidgetTheme.PHOTO -> WidgetPalette(
                backgroundRes = R.drawable.bg_widget_photo_base,
                wordBoxBgRes = R.drawable.bg_widget_word_overlay,
                primaryText = ContextCompat.getColor(context, R.color.overlay_text_primary),
                secondaryText = ContextCompat.getColor(context, R.color.overlay_text_secondary),
                mutedText = ContextCompat.getColor(context, R.color.overlay_text_muted)
            )
        }
    }

    fun formatJapaneseDate(date: LocalDate, compact: Boolean): String {
        val dow = when (date.dayOfWeek) {
            DayOfWeek.MONDAY -> "月"
            DayOfWeek.TUESDAY -> "火"
            DayOfWeek.WEDNESDAY -> "水"
            DayOfWeek.THURSDAY -> "木"
            DayOfWeek.FRIDAY -> "金"
            DayOfWeek.SATURDAY -> "土"
            DayOfWeek.SUNDAY -> "日"
        }
        return if (compact) {
            "${date.monthValue}/${date.dayOfMonth}($dow)"
        } else {
            "${date.monthValue}月${date.dayOfMonth}日($dow)"
        }
    }
}
