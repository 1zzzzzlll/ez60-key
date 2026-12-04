package net.neet.zoom.ui.manual

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import net.neet.zoom.BuildConfig

/**
 * 说明书 H5 独立页面；WebView 进程内复用，
 * 脚本走磁盘缓存，返回再进不必从头拉。
 */
class ManualWebActivity : ComponentActivity() {

    private lateinit var web: WebView
    private lateinit var titleView: TextView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val heading = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "说明书" }
        if (!url.startsWith("https://")) {
            finish()
            return
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        val dp = resources.displayMetrics.density
        fun dp(v: Int) = (v * dp).toInt()

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(PAGE)
            val back = TextView(context).apply {
                text = "返回"
                setTextColor(TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setOnClickListener { onBackPressedDispatcher.onBackPressed() }
            }
            titleView = TextView(context).apply {
                text = heading
                setTextColor(TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            addView(back)
            addView(titleView)
        }

        status = TextView(this).apply {
            text = "正在加载…"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setBackgroundColor(0xCC111111.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(16), dp(20), dp(16))
            layoutParams = FrameLayout.LayoutParams(
                MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            )
        }
        val stage = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(PAGE)
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(stage)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)

        val (view, cached) = ManualWebHolder.attach(this, url, ::applySettings)
        web = view
        web.setBackgroundColor(Color.WHITE)
        bindClients(heading)
        stage.addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        stage.addView(status)
        if (cached) {
            status.visibility = View.GONE
        } else {
            ManualWebHolder.load(url)
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (web.canGoBack()) web.goBack() else finish()
                }
            },
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun applySettings(view: WebView) {
        val settings = view.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        @Suppress("DEPRECATION")
        settings.databaseEnabled = true
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        // 说明书几乎不改。有缓存就用缓存，避免每次把 2MB 脚本再拉一遍。
        settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.loadsImagesAutomatically = true
        settings.blockNetworkImage = false
        settings.mediaPlaybackRequiresUserGesture = false
        val ua = settings.userAgentString.orEmpty()
        settings.userAgentString =
            if (ua.contains("changan-sda-base")) ua else "$ua changan-sda-base"
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            @Suppress("DEPRECATION")
            WebSettingsCompat.setForceDark(settings, WebSettingsCompat.FORCE_DARK_OFF)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.safeBrowsingEnabled = false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    private fun bindClients(heading: String) {
        titleView.text = heading
        web.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank() && !title.startsWith("http")) {
                    titleView.text = title
                }
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress >= 80) status.visibility = View.GONE
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme.orEmpty()
                return scheme != "http" && scheme != "https"
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.proceed()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                status.visibility = View.GONE
            }
        }
    }

    override fun onPause() {
        if (::web.isInitialized) web.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) web.onResume()
    }

    override fun onDestroy() {
        if (::web.isInitialized) ManualWebHolder.detach(web)
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val PAGE = 0xFF07080A.toInt()
        private const val TEXT = 0xFFE8EAED.toInt()

        fun open(ctx: Context, url: String, title: String) {
            val intent = Intent(ctx, ManualWebActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            if (ctx !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }
    }
}

/** 进程内保住 WebView，返回再进还是刚才那页。退出登录再拆掉。 */
internal object ManualWebHolder {
    private var web: WebView? = null
    private var root: String = ""

    fun attach(activity: ComponentActivity, url: String, setup: (WebView) -> Unit): Pair<WebView, Boolean> {
        val existing = web
        val view = if (existing == null) {
            WebView(activity.applicationContext).also {
                setup(it)
                web = it
            }
        } else {
            (existing.parent as? ViewGroup)?.removeView(existing)
            existing
        }
        val keep = root.isNotEmpty() &&
            root == normalize(url) &&
            !view.url.isNullOrBlank() &&
            view.url != "about:blank"
        return view to keep
    }

    fun load(url: String) {
        root = normalize(url)
        web?.loadUrl(url)
    }

    fun detach(view: WebView) {
        view.webChromeClient = WebChromeClient()
        view.webViewClient = WebViewClient()
        (view.parent as? ViewGroup)?.removeView(view)
    }

    fun release() {
        web?.let { w ->
            (w.parent as? ViewGroup)?.removeView(w)
            w.stopLoading()
            w.destroy()
        }
        web = null
        root = ""
    }

    private fun normalize(url: String) = url.substringBefore('#').trimEnd('/')
}
