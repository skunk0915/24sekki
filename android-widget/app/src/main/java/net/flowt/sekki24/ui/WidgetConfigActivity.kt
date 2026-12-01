package net.flowt.sekki24.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.RadioButton
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import net.flowt.sekki24.R
import net.flowt.sekki24.data.AppLogger
import net.flowt.sekki24.data.CalendarRepository
import net.flowt.sekki24.data.ImageCache
import net.flowt.sekki24.data.TapTargetMode
import net.flowt.sekki24.data.TodayCalendar
import net.flowt.sekki24.data.WidgetPrefs
import net.flowt.sekki24.data.WidgetSettings
import net.flowt.sekki24.data.WidgetTheme
import net.flowt.sekki24.databinding.FragmentSettingsBinding
import net.flowt.sekki24.widget.CompactSekkiWidgetProvider
import net.flowt.sekki24.widget.WidgetScheduler
import net.flowt.sekki24.widget.WidgetSizeTier
import net.flowt.sekki24.widget.WidgetUpdater

/**
 * ホーム画面へのウィジェット配置時および再設定時に開く設定アクティビティ。
 */
class WidgetConfigActivity : AppCompatActivity() {

    private lateinit var binding: FragmentSettingsBinding
    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var today: TodayCalendar
    private var workingSettings: WidgetSettings = WidgetSettings()
    private var cachedPreviewPhoto: Bitmap? = null
    private var previewPhotoStatus: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setResult(RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        binding = FragmentSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        today = CalendarRepository.getInstance(this).getTodayCalendar()
        workingSettings = WidgetPrefs.getSettings(this, appWidgetId)

        binding.settingsScreenTitle.text = getString(R.string.widget_config_title)
        binding.settingsPlacedSummary.text = "見た目とタップ時の動作を選んでウィジェットを配置します。"
        binding.targetWidgetSection.visibility = View.GONE
        binding.pinWidgetSection.visibility = View.GONE
        binding.maintenanceSection.visibility = View.GONE
        binding.btnApplySettings.text = getString(R.string.action_apply_widget)

        setupRadios()
        binding.switchShowWord.isChecked = workingSettings.showSeasonalWord
        binding.switchShowWord.setOnCheckedChangeListener { _, isChecked ->
            workingSettings = workingSettings.copy(showSeasonalWord = isChecked)
            updatePreviews()
        }

        binding.btnApplySettings.setOnClickListener {
            confirmAndFinish()
        }

        ensurePhotoIfNeeded()
        updatePreviews()
    }

    private fun setupRadios() {
        binding.themeRadioGroup.removeAllViews()
        var checkedThemeId = -1
        WidgetTheme.entries.forEach { theme ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                tag = theme
                text = "${theme.label}\n${theme.summary}"
                setPadding(8, 12, 8, 12)
                setTextColor(getColor(R.color.app_text_primary))
            }
            binding.themeRadioGroup.addView(rb)
            if (theme == workingSettings.theme) checkedThemeId = rb.id
        }
        if (checkedThemeId != -1) binding.themeRadioGroup.check(checkedThemeId)
        binding.themeRadioGroup.setOnCheckedChangeListener { group, checkedId ->
            val rb = group.findViewById<RadioButton>(checkedId) ?: return@setOnCheckedChangeListener
            val theme = rb.tag as? WidgetTheme ?: return@setOnCheckedChangeListener
            workingSettings = workingSettings.copy(theme = theme)
            ensurePhotoIfNeeded()
            updatePreviews()
        }

        binding.tapTargetRadioGroup.removeAllViews()
        var checkedTapId = -1
        TapTargetMode.entries.forEach { mode ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                tag = mode
                text = mode.label
                setPadding(8, 10, 8, 10)
                setTextColor(getColor(R.color.app_text_primary))
            }
            binding.tapTargetRadioGroup.addView(rb)
            if (mode == workingSettings.tapTargetMode) checkedTapId = rb.id
        }
        if (checkedTapId != -1) binding.tapTargetRadioGroup.check(checkedTapId)
        binding.tapTargetRadioGroup.setOnCheckedChangeListener { group, checkedId ->
            val rb = group.findViewById<RadioButton>(checkedId) ?: return@setOnCheckedChangeListener
            val mode = rb.tag as? TapTargetMode ?: return@setOnCheckedChangeListener
            workingSettings = workingSettings.copy(tapTargetMode = mode)
            ensurePhotoIfNeeded()
            updatePreviews()
        }
    }

    private fun ensurePhotoIfNeeded() {
        if (workingSettings.theme != WidgetTheme.PHOTO) {
            previewPhotoStatus = null
            return
        }
        val url = WidgetUpdater.resolvePhotoUrl(today, workingSettings)
        val cached = ImageCache.getCachedBitmapSync(this, url, 720, 480)
        if (cached != null) {
            cachedPreviewPhoto = cached
            previewPhotoStatus = null
            return
        }
        cachedPreviewPhoto = null
        previewPhotoStatus = "季節写真を読み込み中..."
        lifecycleScope.launch {
            val res = ImageCache.loadBitmap(this@WidgetConfigActivity, url, 720, 480)
            res.onSuccess { bmp ->
                cachedPreviewPhoto = bmp
                previewPhotoStatus = null
                updatePreviews()
            }.onFailure { err ->
                previewPhotoStatus = "写真取得失敗: ${err.message ?: "オフライン"}"
                updatePreviews()
            }
        }
    }

    private fun updatePreviews() {
        WidgetPreviewHelper.renderPreview(
            context = this,
            container = binding.previewCompactContainer,
            tier = WidgetSizeTier.COMPACT,
            today = today,
            settings = workingSettings,
            photoBitmap = cachedPreviewPhoto,
            statusNote = previewPhotoStatus
        )
        WidgetPreviewHelper.renderPreview(
            context = this,
            container = binding.previewStandardContainer,
            tier = WidgetSizeTier.STANDARD,
            today = today,
            settings = workingSettings,
            photoBitmap = cachedPreviewPhoto,
            statusNote = previewPhotoStatus
        )
    }

    private fun confirmAndFinish() {
        WidgetPrefs.saveSettings(this, appWidgetId, workingSettings)
        val manager = AppWidgetManager.getInstance(this)
        val info = manager.getAppWidgetInfo(appWidgetId)
        val isCompact = info?.provider?.className == CompactSekkiWidgetProvider::class.java.name
        val defaultTier = if (isCompact) WidgetSizeTier.COMPACT else WidgetSizeTier.STANDARD

        WidgetUpdater.updateWidget(this, manager, appWidgetId, defaultTier)
        WidgetScheduler.scheduleNextMidnightUpdate(this)
        AppLogger.info(this, "WidgetConfigActivity", "ウィジェット配置完了 id=$appWidgetId theme=${workingSettings.theme}")

        val resultIntent = Intent().apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }
}
