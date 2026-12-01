package net.flowt.sekki24.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import net.flowt.sekki24.data.AppLogger
import net.flowt.sekki24.data.CalendarItemType
import net.flowt.sekki24.databinding.ActivityMainBinding
import net.flowt.sekki24.widget.WidgetScheduler
import net.flowt.sekki24.widget.WidgetUpdater

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var lastRequestedUrl: String = BASE_URL
    private var hasMainFrameError: Boolean = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        WidgetScheduler.scheduleNextMidnightUpdate(this)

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
            databaseEnabled = true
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

                // こよみ一覧（calendar.php）表示時のみ、既存デザインに馴染むウィジェット設定ボタンを差し込む
                val parsed = Uri.parse(url)
                val isCalendarPage = parsed.host == ALLOWED_HOST &&
                    (parsed.path?.endsWith("calendar.php") == true)
                updateSystemBarAppearance(isLightPage = isCalendarPage)
                if (isCalendarPage) {
                    injectWidgetSettingsButton(view)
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

    private fun injectWidgetSettingsButton(webView: WebView) {
        val js = """
            (function() {
              if (!window.$JS_BRIDGE_NAME) return;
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

              var btn = document.createElement('button');
              btn.type = 'button';
              btn.id = 'android-widget-settings-btn';
              btn.textContent = 'ウィジェット設定';
              btn.style.background = '#f6f5f0';
              btn.style.color = '#6a584c';
              btn.style.border = '1px solid #d7c4bb';
              btn.style.borderRadius = '5px';
              btn.style.padding = '8px 14px';
              btn.style.fontSize = '0.9rem';
              btn.style.fontFamily = "'Noto Serif JP', serif";
              btn.style.cursor = 'pointer';
              btn.addEventListener('click', function() {
                window.$JS_BRIDGE_NAME.openWidgetSettings();
              });

              var summary = document.createElement('span');
              summary.id = 'android-widget-summary-text';
              summary.textContent = window.$JS_BRIDGE_NAME.getWidgetSummary();
              summary.style.fontSize = '0.8rem';
              summary.style.color = '#6a584c';

              area.appendChild(btn);
              area.appendChild(summary);
              todayInfo.appendChild(area);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun openWidgetSettings() {
        startActivity(Intent(this, WidgetSettingsActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        val currentUrl = binding.webView.url
        if (currentUrl != null && Uri.parse(currentUrl).path?.endsWith("calendar.php") == true) {
            injectWidgetSettingsButton(binding.webView)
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
