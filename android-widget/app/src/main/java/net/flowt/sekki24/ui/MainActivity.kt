package net.flowt.sekki24.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import net.flowt.sekki24.data.AppLogger
import net.flowt.sekki24.data.CalendarItemType
import net.flowt.sekki24.databinding.ActivityMainBinding
import net.flowt.sekki24.notification.CalendarNotificationManager
import net.flowt.sekki24.notification.NotificationPrefs
import net.flowt.sekki24.notification.NotificationSettings
import net.flowt.sekki24.notification.NotifyFrequency
import net.flowt.sekki24.widget.WidgetScheduler
import net.flowt.sekki24.widget.WidgetUpdater
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var lastRequestedUrl: String = BASE_URL
    private var hasMainFrameError: Boolean = false
    private var pendingNotificationSettings: NotificationSettings? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pending = pendingNotificationSettings
            pendingNotificationSettings = null
            if (granted && pending != null) {
                enableNotificationInternal(pending)
            } else {
                AppLogger.warn(this, "MainActivity", "POST_NOTIFICATIONS 権限が拒否されました")
                Toast.makeText(
                    this,
                    "通知の許可が必要です。端末のアプリ設定から通知を許可してください。",
                    Toast.LENGTH_LONG
                ).show()
                refreshPushUiInWebView()
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        WidgetScheduler.scheduleNextMidnightUpdate(this)
        CalendarNotificationManager.ensureChannel(this)
        CalendarNotificationManager.scheduleIfEnabled(this)

        setupWebView()
        setupBackNavigation()

        binding.btnWebRetry.setOnClickListener {
            loadUrl(lastRequestedUrl)
        }
        binding.btnErrorOpenWidgetSettings.setOnClickListener {
            openWidgetSettings()
        }

        val initialUrl = buildUrlFromIntent(intent)
        AppLogger.info(this, "MainActivity", "WebView起動: $initialUrl")
        loadUrl(initialUrl)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = buildUrlFromIntent(intent)
        AppLogger.info(this, "MainActivity", "WebView遷移: $url")
        loadUrl(url)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val wv = binding.webView
        wv.setBackgroundColor(Color.BLACK)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            userAgentString = "$userAgentString Sekki24AndroidApp/1.0"
        }

        wv.addJavascriptInterface(AndroidBridge(), JS_BRIDGE_NAME)
        wv.webChromeClient = WebChromeClient()

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val uri = request.url
                if (uri.host == ALLOWED_HOST) {
                    return false
                }
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                }
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                binding.webProgress.visibility = View.GONE
                if (!hasMainFrameError) {
                    binding.webErrorOverlay.visibility = View.GONE
                    binding.webView.visibility = View.VISIBLE
                }

                val parsed = Uri.parse(url)
                val isCalendarPage = parsed.host == ALLOWED_HOST &&
                    (parsed.path?.endsWith("calendar.php") == true)
                updateSystemBarAppearance(isLightPage = isCalendarPage)
                if (isCalendarPage) {
                    injectCalendarAndroidFeatures(view)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) {
                    hasMainFrameError = true
                    val desc = error.description?.toString() ?: "通信エラー"
                    AppLogger.warn(
                        this@MainActivity,
                        "MainActivity",
                        "WebView 読み込み失敗 url=${request.url} code=${error.errorCode} desc=$desc"
                    )
                    binding.webProgress.visibility = View.GONE
                    binding.webErrorMessage.text = "${request.url}\n$desc"
                    binding.webErrorOverlay.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun updateSystemBarAppearance(isLightPage: Boolean) {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightPage
            isAppearanceLightNavigationBars = isLightPage
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun loadUrl(url: String) {
        lastRequestedUrl = url
        hasMainFrameError = false
        binding.webErrorOverlay.visibility = View.GONE
        binding.webProgress.visibility = View.VISIBLE
        binding.webView.loadUrl(url)
    }

    private fun buildUrlFromIntent(intent: Intent?): String {
        val type = CalendarItemType.fromKey(intent?.getStringExtra(EXTRA_ITEM_TYPE))
        val idx = intent?.getIntExtra(EXTRA_ITEM_INDEX, -1) ?: -1
        return if (type != null && idx >= 0) {
            "${BASE_URL}index.php?type=${type.key}&idx=$idx"
        } else {
            BASE_URL
        }
    }

    /**
     * こよみ一覧（calendar.php）にて:
     * 1. WebView で「プッシュ非対応」となる既存通知UIを Android ネイティブ通知へそのまま接続
     * 2. 「ウィジェット設定」ボタンを既存デザインに馴染む形で追加
     */
    private fun injectCalendarAndroidFeatures(webView: WebView) {
        val js = """
            (function() {
              if (!window.$JS_BRIDGE_NAME) return;

              window.__sekkiRefreshPushUi = function() {
                var state = JSON.parse(window.$JS_BRIDGE_NAME.getNotificationStateJson());
                var hourSel = document.getElementById('push-hour-input');
                var minSel = document.getElementById('push-minute-input');
                var freqSel = document.getElementById('push-frequency-input');
                var btn = document.getElementById('push-subscribe-btn');
                if (!btn || !hourSel || !minSel) return;

                hourSel.value = state.hour;
                minSel.value = state.minute;
                if (freqSel) freqSel.value = state.frequency;

                btn.disabled = false;
                if (state.enabled) {
                  btn.textContent = '通知をOFFにする';
                  hourSel.disabled = true;
                  minSel.disabled = true;
                  if (freqSel) freqSel.disabled = true;
                } else {
                  btn.textContent = '通知をONにする';
                  hourSel.disabled = false;
                  minSel.disabled = false;
                  if (freqSel) freqSel.disabled = false;
                }
              };

              function bindNativePushUi() {
                var btn = document.getElementById('push-subscribe-btn');
                if (!btn) return false;
                if (!btn.dataset.androidBound) {
                  btn.dataset.androidBound = '1';
                  btn.onclick = function(e) {
                    if (e && e.preventDefault) e.preventDefault();
                    var state = JSON.parse(window.$JS_BRIDGE_NAME.getNotificationStateJson());
                    if (state.enabled) {
                      window.$JS_BRIDGE_NAME.disableNotification();
                    } else {
                      var hourSel = document.getElementById('push-hour-input');
                      var minSel = document.getElementById('push-minute-input');
                      var freqSel = document.getElementById('push-frequency-input');
                      var h = hourSel ? parseInt(hourSel.value, 10) : 8;
                      var m = minSel ? parseInt(minSel.value, 10) : 0;
                      var f = freqSel ? freqSel.value : 'sekki-only';
                      window.$JS_BRIDGE_NAME.enableNotification(h, m, f);
                    }
                  };
                }
                window.__sekkiRefreshPushUi();
                return true;
              }

              // js/app.js の DOMContentLoaded 完了タイミング差を吸収するため軽くリトライ
              if (!bindNativePushUi()) {
                setTimeout(bindNativePushUi, 250);
              } else {
                setTimeout(function() { window.__sekkiRefreshPushUi(); }, 150);
              }

              // ウィジェット設定ボタンを .today-info 内へ追加
              var existing = document.getElementById('android-widget-settings-area');
              if (existing) {
                var sub = document.getElementById('android-widget-summary-text');
                if (sub) sub.textContent = window.$JS_BRIDGE_NAME.getWidgetSummary();
                return;
              }
              var todayInfo = document.querySelector('.today-info');
              if (!todayInfo) return;

              var area = document.createElement('div');
              area.id = 'android-widget-settings-area';
              area.style.marginTop = '12px';
              area.style.paddingTop = '12px';
              area.style.borderTop = '1px dashed #d7c4bb';
              area.style.display = 'flex';
              area.style.flexWrap = 'wrap';
              area.style.alignItems = 'center';
              area.style.gap = '10px';

              var wBtn = document.createElement('button');
              wBtn.type = 'button';
              wBtn.id = 'android-widget-settings-btn';
              wBtn.textContent = 'ウィジェット設定';
              wBtn.style.background = '#f6f5f0';
              wBtn.style.color = '#6a584c';
              wBtn.style.border = '1px solid #d7c4bb';
              wBtn.style.borderRadius = '5px';
              wBtn.style.padding = '8px 14px';
              wBtn.style.fontSize = '0.9rem';
              wBtn.style.fontFamily = "'Noto Serif JP', serif";
              wBtn.style.cursor = 'pointer';
              wBtn.addEventListener('click', function() {
                window.$JS_BRIDGE_NAME.openWidgetSettings();
              });

              var summary = document.createElement('span');
              summary.id = 'android-widget-summary-text';
              summary.textContent = window.$JS_BRIDGE_NAME.getWidgetSummary();
              summary.style.fontSize = '0.8rem';
              summary.style.color = '#6a584c';

              area.appendChild(wBtn);
              area.appendChild(summary);
              todayInfo.appendChild(area);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun refreshPushUiInWebView() {
        binding.webView.evaluateJavascript(
            "if (window.__sekkiRefreshPushUi) window.__sekkiRefreshPushUi();",
            null
        )
    }

    private fun requestEnableNotification(hour: Int, minute: Int, frequencyKey: String) {
        val settings = NotificationSettings(
            enabled = true,
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59),
            frequency = NotifyFrequency.fromKey(frequencyKey)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !CalendarNotificationManager.hasNotificationPermission(this)
        ) {
            pendingNotificationSettings = settings
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        enableNotificationInternal(settings)
    }

    private fun enableNotificationInternal(settings: NotificationSettings) {
        NotificationPrefs.clearLastNotifiedDate(this)
        NotificationPrefs.save(this, settings)
        CalendarNotificationManager.scheduleIfEnabled(this)
        refreshPushUiInWebView()
        Toast.makeText(
            this,
            "通知をONにしました（${settings.timeString} / ${settings.frequency.label}）",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun disableNotificationInternal() {
        val current = NotificationPrefs.load(this)
        NotificationPrefs.save(this, current.copy(enabled = false))
        CalendarNotificationManager.cancelScheduled(this)
        refreshPushUiInWebView()
        Toast.makeText(this, "通知をOFFにしました", Toast.LENGTH_SHORT).show()
    }

    private fun openWidgetSettings() {
        startActivity(Intent(this, WidgetSettingsActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        val currentUrl = binding.webView.url
        if (currentUrl != null && Uri.parse(currentUrl).path?.endsWith("calendar.php") == true) {
            injectCalendarAndroidFeatures(binding.webView)
        }
    }

    override fun onDestroy() {
        binding.webView.destroy()
        super.onDestroy()
    }

    private inner class AndroidBridge {
        @JavascriptInterface
        fun openWidgetSettings() {
            runOnUiThread {
                this@MainActivity.openWidgetSettings()
            }
        }

        @JavascriptInterface
        fun getWidgetSummary(): String {
            val placed = WidgetUpdater.getAllPlacedWidgetIds(this@MainActivity)
            return if (placed.isEmpty()) {
                "ホーム画面ウィジェットの追加・テーマ変更"
            } else {
                "配置中 ${placed.size}個（テーマ・表示設定を変更）"
            }
        }

        @JavascriptInterface
        fun getNotificationStateJson(): String {
            val settings = NotificationPrefs.load(this@MainActivity)
            return JSONObject().apply {
                put("enabled", settings.enabled)
                put("hour", "%02d".format(settings.hour))
                put("minute", "%02d".format(settings.minute))
                put("frequency", settings.frequency.key)
            }.toString()
        }

        @JavascriptInterface
        fun enableNotification(hour: Int, minute: Int, frequency: String) {
            runOnUiThread {
                requestEnableNotification(hour, minute, frequency)
            }
        }

        @JavascriptInterface
        fun disableNotification() {
            runOnUiThread {
                disableNotificationInternal()
            }
        }
    }

    companion object {
        const val BASE_URL = "https://72kou.flow-t.net/"
        private const val ALLOWED_HOST = "72kou.flow-t.net"
        private const val JS_BRIDGE_NAME = "SekkiAndroid"

        const val EXTRA_ITEM_TYPE = "extra_item_type"
        const val EXTRA_ITEM_INDEX = "extra_item_index"

        fun createOpenDetailIntent(
            context: Context,
            type: CalendarItemType,
            index: Int
        ): Intent {
            return Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_ITEM_TYPE, type.key)
                putExtra(EXTRA_ITEM_INDEX, index)
            }
        }
    }
}
