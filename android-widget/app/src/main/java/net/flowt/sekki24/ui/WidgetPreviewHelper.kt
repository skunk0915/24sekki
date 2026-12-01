package net.flowt.sekki24.ui

import android.content.Context
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import net.flowt.sekki24.R
import net.flowt.sekki24.data.ImageCache
import net.flowt.sekki24.data.Season
import net.flowt.sekki24.data.TodayCalendar
import net.flowt.sekki24.data.WidgetSettings
import net.flowt.sekki24.data.WidgetTheme
import net.flowt.sekki24.widget.WidgetSizeTier
import net.flowt.sekki24.widget.WidgetUpdater

/**
 * 設定画面・配置設定画面で、実際のウィジェットと同一のレイアウト・テーマを使ってライブプレビューを描画するヘルパー。
 */
object WidgetPreviewHelper {

    fun renderPreview(
        context: Context,
        container: FrameLayout,
        tier: WidgetSizeTier,
        today: TodayCalendar,
        settings: WidgetSettings,
        photoBitmap: Bitmap?,
        statusNote: String? = null
    ) {
        container.removeAllViews()
        val useShadow = settings.theme == WidgetTheme.TRANSPARENT_LIGHT || settings.theme == WidgetTheme.PHOTO
        val layoutRes = when (tier) {
            WidgetSizeTier.COMPACT -> if (useShadow) R.layout.widget_compact_shadow else R.layout.widget_compact_card
            WidgetSizeTier.STANDARD -> if (useShadow) R.layout.widget_standard_shadow else R.layout.widget_standard_card
            WidgetSizeTier.LARGE -> if (useShadow) R.layout.widget_large_shadow else R.layout.widget_large_card
        }

        val view = LayoutInflater.from(context).inflate(layoutRes, container, false)
        val palette = WidgetUpdater.resolvePalette(context, settings.theme)

        val root = view.findViewById<View>(R.id.widget_root)
        root.setBackgroundResource(palette.backgroundRes)

        val bgPhoto = view.findViewById<ImageView>(R.id.widget_bg_photo)
        if (settings.theme == WidgetTheme.PHOTO && photoBitmap != null) {
            val (targetW, targetH) = if (tier == WidgetSizeTier.COMPACT) 640 to 160 else 640 to 320
            val density = context.resources.displayMetrics.density
            val rounded = ImageCache.renderWidgetPhotoBackground(
                source = photoBitmap,
                targetWidth = targetW,
                targetHeight = targetH,
                cornerRadiusPx = 20f * density
            )
            bgPhoto.setImageBitmap(rounded)
            bgPhoto.visibility = View.VISIBLE
        } else {
            bgPhoto.visibility = View.GONE
        }

        val badgeBg = when (today.sekki.season) {
            Season.SPRING -> R.drawable.bg_badge_spring
            Season.SUMMER -> R.drawable.bg_badge_summer
            Season.AUTUMN -> R.drawable.bg_badge_autumn
            Season.WINTER -> R.drawable.bg_badge_winter
        }
        view.findViewById<TextView>(R.id.widget_sekki_badge).apply {
            setBackgroundResource(badgeBg)
            text = today.sekki.name
        }

        view.findViewById<TextView>(R.id.widget_date).apply {
            text = WidgetUpdater.formatJapaneseDate(today.date, compact = tier == WidgetSizeTier.COMPACT)
            setTextColor(palette.mutedText)
        }

        view.findViewById<TextView>(R.id.widget_kou_wamei).apply {
            text = today.kou.wamei
            setTextColor(palette.primaryText)
        }

        val sekkiReading = view.findViewById<TextView>(R.id.widget_sekki_reading)
        val kouReading = view.findViewById<TextView>(R.id.widget_kou_reading)
        sekkiReading.setTextColor(palette.secondaryText)
        kouReading.setTextColor(palette.secondaryText)

        if (tier == WidgetSizeTier.COMPACT) {
            sekkiReading.text = today.sekki.reading
            kouReading.text = "${today.kou.reading} ・ ${today.kou.periodText}"
        } else {
            sekkiReading.text = "${today.sekki.reading} ・ ${today.kou.phaseLabel}（${today.kou.periodText}）"
            kouReading.text = today.kou.reading
            view.findViewById<TextView>(R.id.widget_summary)?.apply {
                text = today.kou.firstSentence()
                setTextColor(palette.secondaryText)
            }
            val inlineWord = view.findViewById<TextView>(R.id.widget_word_inline)
            val firstWord = today.relatedWords.firstOrNull()
            if (inlineWord != null) {
                if (settings.showSeasonalWord && firstWord != null) {
                    inlineWord.text = if (firstWord.hasDistinctReading) {
                        "季節のことば：${firstWord.term}（${firstWord.reading}）"
                    } else {
                        "季節のことば：${firstWord.term}"
                    }
                    inlineWord.setTextColor(palette.mutedText)
                    inlineWord.visibility = View.VISIBLE
                } else {
                    inlineWord.visibility = View.GONE
                }
            }
        }

        view.findViewById<TextView>(R.id.widget_status_note)?.apply {
            if (!statusNote.isNullOrBlank()) {
                text = statusNote
                setTextColor(palette.mutedText)
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }

        container.addView(view)
    }
}
