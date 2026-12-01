package net.flowt.sekki24.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
import net.flowt.sekki24.widget.StandardSekkiWidgetProvider
import net.flowt.sekki24.widget.WidgetSizeTier
import net.flowt.sekki24.widget.WidgetUpdater

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private lateinit var today: TodayCalendar
    private var placedWidgets: List<Pair<Int, Boolean>> = emptyList()
    private var selectedTargetWidgetId: Int = TARGET_ALL
    private var workingSettings: WidgetSettings = WidgetSettings()
    private var cachedPreviewPhoto: Bitmap? = null
    private var previewPhotoStatus: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        today = CalendarRepository.getInstance(ctx).getTodayCalendar()

        setupThemeRadios()
        setupTapTargetRadios()
        refreshPlacedWidgetsUi()
        refreshCacheStats()

        binding.switchShowWord.setOnCheckedChangeListener { _, isChecked ->
            workingSettings = workingSettings.copy(showSeasonalWord = isChecked)
            updatePreviews()
        }

        binding.btnApplySettings.setOnClickListener {
            applyCurrentSettings()
        }

        binding.btnPinCompact.setOnClickListener {
            requestPinWidget(CompactSekkiWidgetProvider::class.java)
        }

        binding.btnPinStandard.setOnClickListener {
            requestPinWidget(StandardSekkiWidgetProvider::class.java)
        }

        binding.btnClearCache.setOnClickListener {
            ImageCache.clearCache(ctx)
            cachedPreviewPhoto = null
            refreshCacheStats()
            updatePreviews()
            Toast.makeText(ctx, "写真キャッシュを削除しました", Toast.LENGTH_SHORT).show()
        }

        binding.btnViewLogs.setOnClickListener {
            showLogDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPlacedWidgetsUi()
        refreshCacheStats()
    }

    private fun refreshPlacedWidgetsUi() {
        val ctx = requireContext()
        placedWidgets = WidgetUpdater.getAllPlacedWidgetIds(ctx)
        val compactCount = placedWidgets.count { it.second }
        val standardCount = placedWidgets.count { !it.second }

        binding.settingsPlacedSummary.text = if (placedWidgets.isEmpty()) {
            "まだホーム画面に配置されていません。下のボタンまたはホーム画面長押しから追加できます。"
        } else {
            "配置中：コンパクト ${compactCount}個 ・ 標準 ${standardCount}個"
        }

        binding.targetWidgetChips.removeAllViews()
        val allChip = Chip(ctx).apply {
            id = View.generateViewId()
            text = if (placedWidgets.isEmpty()) "既定設定（新規配置時）" else "すべてに一括適用"
            isCheckable = true
            isChecked = true
            setOnClickListener {
                selectedTargetWidgetId = TARGET_ALL
                loadSettingsIntoUi(WidgetPrefs.getDefaultSettings(ctx))
            }
        }
        binding.targetWidgetChips.addView(allChip)

        placedWidgets.forEachIndexed { idx, (widgetId, isCompact) ->
            val label = if (isCompact) "コンパクト #${idx + 1}" else "標準 #${idx + 1}"
            val chip = Chip(ctx).apply {
                id = View.generateViewId()
                text = label
                isCheckable = true
                setOnClickListener {
                    selectedTargetWidgetId = widgetId
                    loadSettingsIntoUi(WidgetPrefs.getSettings(ctx, widgetId))
                }
            }
            binding.targetWidgetChips.addView(chip)
        }

        selectedTargetWidgetId = TARGET_ALL
        loadSettingsIntoUi(WidgetPrefs.getDefaultSettings(ctx))
    }

    private fun setupThemeRadios() {
        val ctx = requireContext()
        binding.themeRadioGroup.removeAllViews()
        WidgetTheme.entries.forEach { theme ->
            val rb = RadioButton(ctx).apply {
                id = View.generateViewId()
                tag = theme
                text = "${theme.label}\n${theme.summary}"
                setPadding(8, 12, 8, 12)
                setTextColor(ctx.getColor(R.color.app_text_primary))
            }
            binding.themeRadioGroup.addView(rb)
        }
        binding.themeRadioGroup.setOnCheckedChangeListener { group, checkedId ->
            val rb = group.findViewById<RadioButton>(checkedId) ?: return@setOnCheckedChangeListener
            val theme = rb.tag as? WidgetTheme ?: return@setOnCheckedChangeListener
            workingSettings = workingSettings.copy(theme = theme)
            ensurePhotoForPreviewIfNeeded()
            updatePreviews()
        }
    }

    private fun setupTapTargetRadios() {
        val ctx = requireContext()
        binding.tapTargetRadioGroup.removeAllViews()
        TapTargetMode.entries.forEach { mode ->
            val rb = RadioButton(ctx).apply {
                id = View.generateViewId()
                tag = mode
                text = mode.label
                setPadding(8, 10, 8, 10)
                setTextColor(ctx.getColor(R.color.app_text_primary))
            }
            binding.tapTargetRadioGroup.addView(rb)
        }
        binding.tapTargetRadioGroup.setOnCheckedChangeListener { group, checkedId ->
            val rb = group.findViewById<RadioButton>(checkedId) ?: return@setOnCheckedChangeListener
            val mode = rb.tag as? TapTargetMode ?: return@setOnCheckedChangeListener
            workingSettings = workingSettings.copy(tapTargetMode = mode)
            ensurePhotoForPreviewIfNeeded()
            updatePreviews()
        }
    }

    private fun loadSettingsIntoUi(settings: WidgetSettings) {
        workingSettings = settings
        for (i in 0 until binding.themeRadioGroup.childCount) {
            val rb = binding.themeRadioGroup.getChildAt(i) as? RadioButton ?: continue
            if (rb.tag == settings.theme) {
                binding.themeRadioGroup.check(rb.id)
                break
            }
        }
        for (i in 0 until binding.tapTargetRadioGroup.childCount) {
            val rb = binding.tapTargetRadioGroup.getChildAt(i) as? RadioButton ?: continue
            if (rb.tag == settings.tapTargetMode) {
                binding.tapTargetRadioGroup.check(rb.id)
                break
            }
        }
        binding.switchShowWord.isChecked = settings.showSeasonalWord
        ensurePhotoForPreviewIfNeeded()
        updatePreviews()
    }

    private fun ensurePhotoForPreviewIfNeeded() {
        if (workingSettings.theme != WidgetTheme.PHOTO) {
            previewPhotoStatus = null
            return
        }
        val ctx = requireContext()
        val url = WidgetUpdater.resolvePhotoUrl(today, workingSettings)
        val cached = ImageCache.getCachedBitmapSync(ctx, url, 720, 480)
        if (cached != null) {
            cachedPreviewPhoto = cached
            previewPhotoStatus = null
            return
        }
        cachedPreviewPhoto = null
        previewPhotoStatus = "季節写真を読み込み中..."
        viewLifecycleOwner.lifecycleScope.launch {
            val res = ImageCache.loadBitmap(ctx, url, 720, 480)
            if (_binding == null) return@launch
            res.onSuccess { bmp ->
                cachedPreviewPhoto = bmp
                previewPhotoStatus = null
                refreshCacheStats()
                updatePreviews()
            }.onFailure { err ->
                previewPhotoStatus = "写真取得失敗: ${err.message ?: "オフライン"}"
                updatePreviews()
            }
        }
    }

    private fun updatePreviews() {
        val ctx = requireContext()
        WidgetPreviewHelper.renderPreview(
            context = ctx,
            container = binding.previewCompactContainer,
            tier = WidgetSizeTier.COMPACT,
            today = today,
            settings = workingSettings,
            photoBitmap = cachedPreviewPhoto,
            statusNote = previewPhotoStatus
        )
        WidgetPreviewHelper.renderPreview(
            context = ctx,
            container = binding.previewStandardContainer,
            tier = WidgetSizeTier.STANDARD,
            today = today,
            settings = workingSettings,
            photoBitmap = cachedPreviewPhoto,
            statusNote = previewPhotoStatus
        )
    }

    private fun applyCurrentSettings() {
        val ctx = requireContext()
        val manager = AppWidgetManager.getInstance(ctx)
        if (selectedTargetWidgetId == TARGET_ALL) {
            if (placedWidgets.isEmpty()) {
                WidgetPrefs.saveSettings(ctx, 0, workingSettings)
            } else {
                placedWidgets.forEach { (id, _) ->
                    WidgetPrefs.saveSettings(ctx, id, workingSettings)
                }
            }
            WidgetUpdater.updateAllWidgets(ctx, reason = "settings_apply_all")
            Toast.makeText(ctx, "設定を保存し、ウィジェットに反映しました", Toast.LENGTH_SHORT).show()
        } else {
            WidgetPrefs.saveSettings(ctx, selectedTargetWidgetId, workingSettings)
            val isCompact = placedWidgets.firstOrNull { it.first == selectedTargetWidgetId }?.second ?: false
            WidgetUpdater.updateWidget(
                context = ctx,
                manager = manager,
                appWidgetId = selectedTargetWidgetId,
                defaultTier = if (isCompact) WidgetSizeTier.COMPACT else WidgetSizeTier.STANDARD
            )
            Toast.makeText(ctx, "選択したウィジェットに反映しました", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestPinWidget(providerClass: Class<*>) {
        val ctx = requireContext()
        val manager = AppWidgetManager.getInstance(ctx)
        if (!manager.isRequestPinAppWidgetSupported) {
            Toast.makeText(
                ctx,
                "お使いのランチャーでは直接追加に非対応です。ホーム画面を長押しして「ウィジェット」から追加してください。",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        // 現在の選択設定を既定設定として保存してからピン留めリクエスト
        WidgetPrefs.saveSettings(ctx, 0, workingSettings)
        val provider = ComponentName(ctx, providerClass)
        val ok = manager.requestPinAppWidget(provider, null, null)
        if (!ok) {
            Toast.makeText(ctx, "ウィジェットの追加リクエストを開始できませんでした", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshCacheStats() {
        val ctx = requireContext()
        val (count, bytes) = ImageCache.getCacheStats(ctx)
        val logBytes = AppLogger.getLogSizeBytes(ctx)
        binding.cacheStatsText.text =
            "写真キャッシュ：${count}枚（${formatSize(bytes)}） ／ ログ：${formatSize(logBytes)}（上限10MB）"
    }

    private fun showLogDialog() {
        val ctx = requireContext()
        val text = AppLogger.readRecentLines(ctx, 80)
        MaterialAlertDialogBuilder(ctx)
            .setTitle("動作ログ（直近80行）")
            .setMessage(text)
            .setPositiveButton("閉じる", null)
            .setNeutralButton("ログ削除") { _, _ ->
                AppLogger.clearLogs(ctx)
                refreshCacheStats()
                Toast.makeText(ctx, "ログを削除しました", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun formatSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "${bytes} B"
            bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
            else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TARGET_ALL = -1
    }
}
