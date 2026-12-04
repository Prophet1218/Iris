package com.example.iris

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.iris.Settings.Companion.t
import kotlin.math.abs

/**
 * Iris: Instagram in its own app. Each tab is a page of instagram.com (kept alive, so switching
 * is instant); the site's own bottom bar is hidden and replaced by the shared liquid glass tab bar
 * of the other apps (Lucent's glass: lens, spring capsule, magnifying drop, glowing active icon,
 * collapsing on scroll), with a glass band under the status bar and a glass pull-to-refresh ball.
 */
class MainActivity : AppCompatActivity(), SettingsPage.Host {

    private enum class Tab(val path: String?, val icon: Int, val label: Int) {
        HOME("/", R.drawable.ic_home, R.string.tab_home),
        REELS("/reels/", R.drawable.ic_reels, R.string.tab_reels),
        MESSAGES("/direct/inbox/", R.drawable.ic_send, R.string.tab_messages),
        SEARCH("/explore/", R.drawable.ic_search, R.string.tab_search),
        PROFILE(null, R.drawable.ic_person, R.string.tab_profile)
    }

    private val all = Tab.values()

    /** The tabs in the bar (Reels can be hidden in the settings). */
    private var shown: List<Tab> = all.toList()
    private val tabCount get() = shown.size
    private fun indexOf(t: Tab) = shown.indexOf(t).coerceAtLeast(0)

    private lateinit var settings: Settings
    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var dock: FrameLayout
    private lateinit var tabBar: FrameLayout
    private lateinit var tabIndicator: View
    private lateinit var tabs: LinearLayout
    private lateinit var collapsedIcon: ImageView
    private lateinit var ghosts: GhostLayer
    private lateinit var savePill: LinearLayout
    private lateinit var bubbleScrim: View

    private val webs = arrayOfNulls<WebView>(all.size)
    private val refreshers = arrayOfNulls<SwipeRefreshLayout>(all.size)
    private val circles = arrayOfNulls<View>(all.size)
    private val atTop = BooleanArray(all.size) { true }
    /**
     * What the page in each tab shows: a normal page, Reels (the page sits between the status bar
     * and the glass bar, like in the Instagram app), or a full-screen page with its own text field
     * (a chat or the comments), where the glass bar steps aside.
     */
    private val mode = IntArray(all.size)

    private fun modeFor(url: String?): Int {
        val path = url?.let { Uri.parse(it).path } ?: return MODE_NORMAL
        return when {
            path.startsWith("/direct/t/") || path.contains("/comments") -> MODE_FULL
            path.startsWith("/reels/") || path.startsWith("/reel/") -> MODE_REELS
            else -> MODE_NORMAL
        }
    }

    private fun setMode(t: Tab, url: String?) {
        val m = modeFor(url)
        if (m == mode[t.ordinal]) return
        mode[t.ordinal] = m
        placePage(t)
        webs[t.ordinal]?.evaluateJavascript(WebScript.build(config(t)), null)
        if (t == tab) {
            updateDock()
            if (m == MODE_REELS) setBarCollapsed(false)
        }
    }

    /** Reels: the page fits between the status bar and the glass bar; everything else is edge to edge. */
    private fun placePage(t: Tab) {
        val srl = refreshers[t.ordinal] ?: return
        val lp = srl.layoutParams as FrameLayout.LayoutParams
        val reels = mode[t.ordinal] == MODE_REELS && imeBottom == 0
        val top = if (reels) statusTop else 0
        val bottom = if (reels) navBottom + dp(12) + dp(56) + dp(12) else 0
        if (lp.topMargin != top || lp.bottomMargin != bottom) {
            lp.topMargin = top
            lp.bottomMargin = bottom
            srl.layoutParams = lp
        }
    }
    /** Whether the page was loaded while signed in (if not, it's reloaded after signing in). */
    private val loadedSignedIn = BooleanArray(all.size)

    private var settingsPage: SettingsPage? = null

    private var lens: LensEffect? = null
    private var lensOn = false
    private var statusTop = 0
    private var navBottom = 0
    private var imeBottom = 0

    private var tab = Tab.HOME
    private val tabViews = ArrayList<LinearLayout>()
    private val tabHalos = ArrayList<ImageView>()
    private val tabIconViews = ArrayList<ImageView>()
    private var tabBarBg: HoleDrawable? = null
    private var indicatorFrost: GradientDrawable? = null
    private var indicatorGlass: GlassSkinDrawable? = null
    private val tabGhost = FloatArray(all.size)
    private val capWin = RectF()
    private val capLocTmp = IntArray(2)

    // collapsing tab bar
    private var barCollapse = 0f
    private var collapseTarget = 0f
    private var collapseAnim: ValueAnimator? = null

    // pressed / dragged glass capsule
    private var pressP = 0f
    private var touchDownX = 0f
    private var draggingTab = false
    private var longPressed = false
    private var lastTickIndex = -1
    private val longPress = Runnable {
        if (!draggingTab && shown.getOrNull((touchDownX / tabWidth()).toInt()) == Tab.PROFILE) {
            longPressed = true
            pressTarget = 0f
            startCapsule()
            haptic(HapticFeedbackConstants.LONG_PRESS)
            openSettings()
        }
    }

    // media saved with a long press
    private var pendingMedia: String? = null
    private var pendingKind = "image"
    private val hidePill = Runnable { showSavePill(false) }

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val pickFile = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCallback = null
    }

    private val prefs by lazy { getSharedPreferences("iris", Context.MODE_PRIVATE) }
    private val userAgent by lazy {
        // the plain Chrome user agent: without the WebView marks Instagram serves its full mobile site
        WebSettings.getDefaultUserAgent(this)
            .replace("; wv", "")
            .replace(Regex("Version/\\d+(\\.\\d+)* "), "")
    }

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private fun dpf(v: Float) = v * density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        settings = Settings(this)
        applyGlassSettings()
        shown = visibleTabs()
        buildViews()
        setupGlass()
        setupTabs()
        setupGhosts()
        setupInsets()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val w = webs[tab.ordinal]
                when {
                    settingsPage != null -> closeSettings()
                    w != null && w.canGoBack() -> w.goBack()
                    barCollapse > 0.5f -> setBarCollapsed(false)
                    tab != Tab.HOME -> selectTab(Tab.HOME)
                    else -> moveTaskToBack(true)
                }
            }
        })

        selectTab(Tab.HOME, animate = false)
    }

    override fun onResume() {
        super.onResume()
        webs[tab.ordinal]?.onResume()
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
        webs.forEach { it?.onPause() }
    }

    override fun onDestroy() {
        webs.forEach { it?.destroy() }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // light / dark switch: new glass skins, icon colours and page colours
        root.setBackgroundColor(getColor(R.color.app_bg))
        content.setBackgroundColor(getColor(R.color.app_bg))
        applySkins()
        applyBars()
        updateTabVisuals()
        pushConfig()
    }

    private fun haptic(kind: Int = HapticFeedbackConstants.CLOCK_TICK) {
        if (settings.haptics) root.performHapticFeedback(kind)
    }

    private fun visibleTabs(): List<Tab> = all.filter { !(it == Tab.REELS && settings.hideReels) }

    private fun applyGlassSettings() {
        Glass.dispersion = settings.dispersion
        Glass.refraction = settings.refraction / 100f
        Glass.reduceTransparency = settings.reduceTransparency
    }

    // ================================================================ views

    private fun buildViews() {
        root = FrameLayout(this).apply {
            clipChildren = false
            setBackgroundColor(getColor(R.color.app_bg))
        }
        // everything the glass refracts
        content = FrameLayout(this).apply { setBackgroundColor(getColor(R.color.app_bg)) }
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // "save" pill that shows up after a long press on a picture
        savePill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(18), 0, dp(20), 0)
            visibility = View.GONE
            alpha = 0f
        }
        val si = ImageView(this).apply { setImageResource(R.drawable.ic_download) }
        savePill.addView(si, LinearLayout.LayoutParams(dp(20), dp(20)))
        val st = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        savePill.addView(st, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        savePill.setOnClickListener { saveMedia() }
        // a tap anywhere else closes the bubble
        bubbleScrim = View(this).apply {
            visibility = View.GONE
            setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) showSavePill(false)
                true
            }
        }
        root.addView(bubbleScrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(savePill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48), Gravity.TOP or Gravity.START))

        // floating glass dock with the tab bar
        dock = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        root.addView(dock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56), Gravity.BOTTOM).apply {
            marginStart = dp(16)
            marginEnd = dp(16)
        })
        tabBar = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        dock.addView(tabBar, FrameLayout.LayoutParams(dp(200), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        tabIndicator = View(this)
        tabBar.addView(tabIndicator, FrameLayout.LayoutParams(0, dp(46), Gravity.CENTER_VERTICAL))
        tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabBar.addView(tabs, FrameLayout.LayoutParams(dp(200), ViewGroup.LayoutParams.MATCH_PARENT))
        collapsedIcon = ImageView(this).apply {
            alpha = 0f
            visibility = View.GONE
            setPadding(dp(16), dp(16), dp(16), dp(16))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        tabBar.addView(collapsedIcon, FrameLayout.LayoutParams(dp(56), dp(56)))

        setContentView(root)
    }

    private fun applyBars() {
        val night = Glass.isNight(this)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }

    // ================================================================ web pages

    private fun signedIn(): Boolean =
        CookieManager.getInstance().getCookie("https://www.instagram.com")?.contains("sessionid=") == true

    private fun urlFor(t: Tab): String {
        val path = t.path ?: prefs.getString(KEY_PROFILE, null) ?: "/"
        return "https://www.instagram.com$path"
    }

    private fun config(t: Tab): WebScript.Config {
        val m = mode[t.ordinal]
        val bottom = when {
            imeBottom > 0 || m == MODE_REELS -> 0
            m == MODE_FULL -> navBottom
            else -> navBottom + dp(12) + dp(56) + dp(16)
        }
        val top = if (m == MODE_REELS && imeBottom == 0) 0 else statusTop
        return WebScript.Config((top / density).toInt(), (bottom / density).toInt(), Glass.isNight(this), settings)
    }

    private fun pushConfig() {
        for (t in all) webs[t.ordinal]?.evaluateJavascript(WebScript.build(config(t)), null)
    }

    /** The bar is hidden while the keyboard is open or a chat fills the screen. */
    private fun updateDock() {
        val show = imeBottom == 0 && mode[tab.ordinal] != MODE_FULL
        val visibleNow = dock.visibility == View.VISIBLE && dock.alpha > 0.5f
        if (show == visibleNow) return
        dock.animate().cancel()
        if (show) {
            dock.visibility = View.VISIBLE
            dock.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator(1.6f))
                .setUpdateListener { root.invalidate() }.start()
        } else {
            dock.animate().alpha(0f).translationY(dpf(24f)).setDuration(180)
                .setUpdateListener { root.invalidate() }
                .withEndAction { dock.visibility = View.GONE }.start()
        }
    }

    private fun isInstagram(host: String?): Boolean = host != null && (
        host == "instagram.com" || host.endsWith(".instagram.com") ||
            host == "facebook.com" || host.endsWith(".facebook.com") ||
            host.endsWith(".fbcdn.net") || host.endsWith(".cdninstagram.com")
        )

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // nothing can open it
        }
    }

    /** Messages from the page script of one tab. */
    private inner class Bridge(private val t: Tab) {
        @JavascriptInterface
        fun profile(path: String) {
            if (!Regex("^/[A-Za-z0-9._]+/$").matches(path)) return
            runOnUiThread {
                val old = prefs.getString(KEY_PROFILE, null)
                if (old != path) prefs.edit().putString(KEY_PROFILE, path).apply()
                // the Profile tab opened the home page while it didn't know the profile yet
                val w = webs[Tab.PROFILE.ordinal]
                if (w != null && old == null) w.loadUrl(urlFor(Tab.PROFILE))
            }
        }

        @JavascriptInterface
        fun scroll(dy: Double, top: Int) {
            runOnUiThread {
                atTop[t.ordinal] = top == 1
                if (t == tab && settingsPage == null) {
                    collapseOnScroll((dy * density).toFloat(), top == 1)
                    root.invalidate()
                }
            }
        }

        @JavascriptInterface
        fun media(url: String, kind: String, x: Double, y: Double) {
            runOnUiThread { onMedia(url, kind, (x * density).toFloat(), (y * density).toFloat()) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun webFor(t: Tab): WebView {
        webs[t.ordinal]?.let { return it }
        val w = WebView(this)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = userAgent
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        // Instagram's own dark theme follows the phone; don't let the WebView darken it again
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(w.settings, false)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        w.setBackgroundColor(getColor(R.color.app_bg))
        w.addJavascriptInterface(Bridge(t), "IrisBridge")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(w, WebScript.build(config(t)), setOf("https://www.instagram.com"))
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme ?: return true
                if (scheme != "http" && scheme != "https") return true  // "open in the app" links
                val host = uri.host
                if (host == "l.instagram.com") {
                    // Instagram's link wrapper: open the real address outside
                    uri.getQueryParameter("u")?.let { openExternal(Uri.parse(it)) }
                    return true
                }
                if (isInstagram(host)) return false
                openExternal(uri)
                return true
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                setMode(t, url)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                atTop[t.ordinal] = true
                setMode(t, url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(WebScript.build(config(t)), null)
                if (signedIn()) loadedSignedIn[t.ordinal] = true
                refreshers[t.ordinal]?.isRefreshing = false
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                return try {
                    pickFile.launch(fileChooserParams.createIntent())
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }

        // pull down at the top to refresh; the circle is a little ball of liquid glass
        val srl = SwipeRefreshLayout(this)
        srl.setColorSchemeColors(if (Glass.isNight(this)) Color.WHITE else Color.rgb(40, 44, 52))
        srl.setOnChildScrollUpCallback { _, _ -> !atTop[t.ordinal] }
        srl.setOnRefreshListener {
            haptic(HapticFeedbackConstants.CONTEXT_CLICK)
            w.reload()
            srl.postDelayed({ srl.isRefreshing = false }, 12000)
        }
        srl.addView(w, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        circles[t.ordinal] = glassCircle(srl)
        srl.setProgressViewOffset(true, statusTop - dp(44), statusTop + dp(40))
        // the settings page (if open) stays on top
        val at = settingsPage?.let { content.indexOfChild(it) } ?: -1
        content.addView(srl, if (at >= 0) at else content.childCount,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        refreshers[t.ordinal] = srl
        webs[t.ordinal] = w
        mode[t.ordinal] = modeFor(urlFor(t))
        placePage(t)
        loadedSignedIn[t.ordinal] = signedIn()
        w.loadUrl(urlFor(t))
        return w
    }

    /** Turns the refresh circle into glass (same trick as Lucent); null if not possible. */
    private fun glassCircle(srl: SwipeRefreshLayout): View? = try {
        val f = SwipeRefreshLayout::class.java.getDeclaredField("mCircleView")
        f.isAccessible = true
        (f.get(srl) as? View)?.apply {
            background = Glass.skin(this@MainActivity, null, lensOn)
            elevation = 0f
            outlineProvider = ViewOutlineProvider.BACKGROUND
            try {
                val pd = SwipeRefreshLayout::class.java.getDeclaredField("mProgress")
                pd.isAccessible = true
                val prog = pd.get(srl)
                val ringF = prog!!.javaClass.getDeclaredField("mRing")
                ringF.isAccessible = true
                val ring = ringF.get(prog)
                for (name in listOf("mPaint", "mArrowPaint")) {
                    val pf = ring!!.javaClass.getDeclaredField(name)
                    pf.isAccessible = true
                    (pf.get(ring) as? android.graphics.Paint)?.setShadowLayer(dpf(4f), 0f, 0f, Color.argb(200, 255, 255, 255))
                }
            } catch (e: Exception) {
                // no glow then
            }
        }
    } catch (e: Exception) {
        srl.setProgressBackgroundColorSchemeColor(if (Glass.isNight(this)) Color.rgb(36, 38, 46) else Color.WHITE)
        null
    }

    private fun pushInsetsToPages() {
        for (t in all) {
            val srl = refreshers[t.ordinal] ?: continue
            val off = if (mode[t.ordinal] == MODE_REELS) 0 else statusTop
            srl.setProgressViewOffset(true, off - dp(44), off + dp(40))
            placePage(t)
        }
        pushConfig()
    }

    // ================================================================ saving media

    private fun onMedia(url: String, kind: String, x: Float, y: Float) {
        if (!url.startsWith("http")) {
            Toast.makeText(this, t("Ez a videó nem menthető (az Instagram darabokban küldi)", "This video can't be saved (Instagram streams it in pieces)"), Toast.LENGTH_SHORT).show()
            return
        }
        pendingMedia = url
        pendingKind = kind
        haptic(HapticFeedbackConstants.LONG_PRESS)
        (savePill.getChildAt(1) as TextView).text = t("Letöltés", "Download")
        // the bubble pops up just above the finger (below it if there's no room above)
        savePill.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(dp(48), View.MeasureSpec.EXACTLY))
        val w = savePill.measuredWidth
        val h = dp(48)
        val bx = (x - w / 2f).coerceIn(dpf(12f), (root.width - w - dp(12)).toFloat().coerceAtLeast(dpf(12f)))
        var by = y - h - dpf(28f)
        val below = by < statusTop + dpf(8f)
        if (below) by = y + dpf(28f)
        val lp = savePill.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = bx.toInt()
        lp.topMargin = by.toInt()
        savePill.layoutParams = lp
        savePill.pivotX = (x - bx).coerceIn(0f, w.toFloat())
        savePill.pivotY = if (below) 0f else h.toFloat()
        showSavePill(true)
    }

    private fun showSavePill(show: Boolean) {
        savePill.removeCallbacks(hidePill)
        savePill.animate().cancel()
        if (show) {
            bubbleScrim.visibility = View.VISIBLE
            savePill.visibility = View.VISIBLE
            savePill.alpha = 0f
            savePill.scaleX = 0.5f
            savePill.scaleY = 0.5f
            savePill.translationY = 0f
            savePill.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(OvershootInterpolator(1.6f))
                .setUpdateListener { root.invalidate() }.start()
            savePill.postDelayed(hidePill, 5000)
        } else {
            bubbleScrim.visibility = View.GONE
            if (savePill.visibility != View.VISIBLE) return
            savePill.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(160)
                .setUpdateListener { root.invalidate() }
                .withEndAction { savePill.visibility = View.GONE }.start()
        }
    }

    private fun saveMedia() {
        val url = pendingMedia ?: return
        showSavePill(false)
        try {
            val video = pendingKind == "video"
            val ext = if (video) "mp4" else "jpg"
            val name = "iris_${System.currentTimeMillis()}.$ext"
            val req = DownloadManager.Request(Uri.parse(url))
                .addRequestHeader("User-Agent", userAgent)
                .addRequestHeader("Referer", "https://www.instagram.com/")
                .setTitle(name)
                .setMimeType(if (video) "video/mp4" else "image/jpeg")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_PICTURES, "Iris/$name")
            CookieManager.getInstance().getCookie(url)?.let { req.addRequestHeader("Cookie", it) }
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            haptic(HapticFeedbackConstants.CONTEXT_CLICK)
            Toast.makeText(this, t("Mentés a Képek/Iris mappába", "Saving to Pictures/Iris"), Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, t("Nem sikerült menteni", "Couldn't save it"), Toast.LENGTH_SHORT).show()
        }
    }

    // ================================================================ settings

    private fun openSettings() {
        if (settingsPage != null) return
        val page = SettingsPage(this, settings, this)
        page.applySkin(lensOn)
        page.applyInsets(statusTop, navBottom + dp(12) + dp(56) + dp(24))
        page.scroll.setOnScrollChangeListener { _, _, _, _, _ -> root.invalidate() }
        content.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        settingsPage = page
        webs[tab.ordinal]?.evaluateJavascript(WebScript.PAUSE_MEDIA, null)
        setBarCollapsed(false)
        page.translationX = dpf(60f)
        page.alpha = 0f
        page.animate().translationX(0f).alpha(1f).setDuration(320).setInterpolator(DecelerateInterpolator(1.8f))
            .setUpdateListener { root.invalidate() }.start()
    }

    private fun closeSettings() {
        val page = settingsPage ?: return
        settingsPage = null
        page.animate().translationX(dpf(60f)).alpha(0f).setDuration(220).setInterpolator(DecelerateInterpolator())
            .setUpdateListener { root.invalidate() }
            .withEndAction { content.removeView(page) }.start()
    }

    override fun onClose() = closeSettings()

    override fun tick() = haptic()

    override fun onGlassChanged() {
        val wasLens = lensOn
        applyGlassSettings()
        if (Glass.lensSupported() != wasLens) {
            lens?.clear()
            lens = null
            setupLens()
            applySkins()
            for ((i, srl) in refreshers.withIndex()) if (srl != null) circles[i]?.background = Glass.skin(this, null, lensOn)
            settingsPage?.applySkin(lensOn)
        }
        root.invalidate()
    }

    override fun onBarChanged() {
        if (!settings.collapseBar) setBarCollapsed(false)
        val want = visibleTabs()
        if (want != shown) {
            shown = want
            rebuildTabViews()
            if (tab !in shown) selectTab(Tab.HOME, animate = false)
            placeIndicator(false)
        }
    }

    override fun onContentChanged() = pushConfig()

    override fun onIconChanged(key: String) {
        settings.icon = key
        AppIcons.apply(this, key)
        Toast.makeText(this, t("Az új ikon pár másodperc múlva jelenik meg", "The new icon shows up in a few seconds"), Toast.LENGTH_SHORT).show()
    }

    // ================================================================ glass

    private fun setupLens() {
        lensOn = Glass.lensSupported() && try {
            lens = LensEffect(content).apply {
                // same values as Lucent
                setParams(dpf(30f), dpf(30f), 0.06f)
                // edge light that picks up the colour of the content behind it
                setRim(Color.argb(150, 255, 255, 255), dpf(2.2f))
                setConvex(0f, 0f)
            }
            true
        } catch (e: Throwable) {
            lens = null
            false
        }
    }

    private fun setupGlass() {
        setupLens()
        applySkins()
        applyBars()
        root.viewTreeObserver.addOnPreDrawListener {
            if (dock.width > 0) layoutCapsule()
            updateLens()
            true
        }
    }

    private fun applySkins() {
        val bg = HoleDrawable(Glass.skin(this, null, lensOn))
        tabBarBg = bg
        tabBar.background = bg
        tabBar.outlineProvider = null
        savePill.background = Glass.skin(this, null, lensOn)
        val text = Glass.textColor(this)
        (savePill.getChildAt(0) as ImageView).setColorFilter(text)
        (savePill.getChildAt(1) as TextView).setTextColor(text)
        collapsedIcon.setColorFilter(text)
        val night = Glass.isNight(this)
        // resting capsule: frosted; pressed: clear liquid glass (rim + sheen over the lens)
        val frost = GradientDrawable().apply {
            cornerRadius = dpf(100f)
            setColor(if (night) Color.argb(46, 255, 255, 255) else Color.argb(22, 0, 0, 0))
        }
        val glass = GlassSkinDrawable(density).apply {
            cornerRadius = null
            setTint(0.12f, null)
            setRim(true)
            setContentColor(if (night) Color.WHITE else Color.argb(200, 255, 255, 255))
            alpha = 0
        }
        indicatorFrost = frost
        indicatorGlass = glass
        tabIndicator.background = LayerDrawable(arrayOf(frost, glass))
    }

    private val tmp = RectF()
    private val loc = IntArray(2)
    private val loc2 = IntArray(2)

    private fun rectOf(v: View, out: RectF) {
        v.getLocationInWindow(loc)
        content.getLocationInWindow(loc2)
        val l = (loc[0] - loc2[0]).toFloat()
        val t = (loc[1] - loc2[1]).toFloat()
        out.set(l, t, l + v.width * v.scaleX, t + v.height * v.scaleY)
    }

    private fun slot(l: LensEffect, index: Int, v: View?, radius: Float?, refr: Float = 1f) {
        if (v == null || v.visibility != View.VISIBLE || v.alpha < 0.02f || v.width == 0) {
            l.clearSlot(index)
            return
        }
        var a = v.alpha
        var p = v.parent as? View
        while (p != null && p !== root) {
            a *= p.alpha
            p = p.parent as? View
        }
        rectOf(v, tmp)
        val r = radius ?: (tmp.height() / 2f)
        // refr < 1: edge-only refraction (icon buttons), sharp inside so the icon stays crisp
        l.setSlot(index, tmp.left, tmp.top, tmp.right, tmp.bottom, r, if (refr < 1f) 0f else dpf(2f),
            a.coerceIn(0f, 1f), if (refr < 1f) -refr else 0f)
    }

    private fun updateLens() {
        val l = lens ?: return
        val dockOn = dock.visibility == View.VISIBLE && dock.alpha > 0.02f
        if (dockOn) {
            // the pressed capsule is a magnifying drop of glass, through a hole in the bar's frost
            if (pressP > 0.01f && tabIndicator.width > 0) {
                val st = (pressP * 1.4f).coerceIn(0f, 1f)
                l.setSlot0Lens(st)
                rectOf(tabIndicator, tmp)
                l.setSlot(0, tmp.left, tmp.top, tmp.right, tmp.bottom, tmp.height() / 2f, dpf(2f) * (1f - st),
                    st * dock.alpha)
            } else {
                l.clearSlot(0)
            }
            slot(l, 2, tabBar, null)
        } else {
            l.clearSlot(0)
            l.clearSlot(2)
        }
        val page = settingsPage
        // the refresh ball: only a faint bend at its rim, so the spinning ring inside isn't distorted
        val circle = circles[tab.ordinal]
        val srl = refreshers[tab.ordinal]
        if (page == null && circle != null && srl != null && circle.visibility == View.VISIBLE &&
            circle.scaleX > 0.15f && circle.alpha > 0.05f && (srl.isRefreshing || circle.top > statusTop - dp(20))
        ) slot(l, 4, circle, null, refr = 0.22f) else l.clearSlot(4)
        slot(l, 5, page?.back, null, refr = 0.8f)
        slot(l, 6, savePill, null)

        // content scrolled under the status bar flows into a soft blur (the glass top band)
        val night = Glass.isNight(this)
        val tint = if (night) Color.argb(90, 0, 0, 0) else Color.argb(70, 255, 255, 255)
        val scrolled = if (page != null) page.scroll.scrollY > 0 else !atTop[tab.ordinal]
        if (scrolled && statusTop > 0 && (page != null || mode[tab.ordinal] != MODE_REELS)) l.setTop(statusTop.toFloat(), dpf(18f), dpf(12f), tint, 0f, true)
        else l.setTop(0f, 0f, 0f, 0, 0f, false)
        l.apply()
    }

    // ================================================================ tabs

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTabs() {
        rebuildTabViews()
        tabs.setOnTouchListener { _, ev -> onTabTouch(ev) }
        // a layout pass of the bar puts the capsule back to its plain size: re-apply ours at once
        tabIndicator.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!capLayout) layoutCapsule()
        }
        collapsedIcon.setOnClickListener { setBarCollapsed(false) }
        dock.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol) dock.post {
                applyDockLayout()
                placeIndicator(false)
            }
        }
    }

    private fun rebuildTabViews() {
        tabs.removeAllViews()
        tabViews.clear()
        tabHalos.clear()
        tabIconViews.clear()
        shown.forEach { t ->
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            // the icon over a blurred copy of itself: the white glow of the active tab
            val frame = FrameLayout(this)
            val halo = ImageView(this)
            halo.setImageResource(t.icon)
            halo.alpha = 0f
            if (Build.VERSION.SDK_INT >= 31) {
                halo.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(dpf(5f), dpf(5f), android.graphics.Shader.TileMode.DECAL))
            }
            frame.addView(halo, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            val iv = ImageView(this)
            iv.setImageResource(t.icon)
            frame.addView(iv, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            frame.clipChildren = false
            item.clipChildren = false
            item.addView(frame, LinearLayout.LayoutParams(dp(40), dp(32)))
            tabHalos.add(halo)
            tabIconViews.add(iv)
            item.contentDescription = getString(t.label)
            tabs.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            tabViews.add(item)
        }
        if (::ghosts.isInitialized) addGhostSources()
        applyDockLayout()
    }

    private fun setupGhosts() {
        ghosts = GhostLayer(this)
        root.addView(ghosts, root.indexOfChild(dock) + 1,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addGhostSources()
    }

    private fun addGhostSources() {
        ghosts.sources.clear()
        tabIconViews.forEachIndexed { i, iv ->
            ghosts.sources.add(GhostLayer.Source(iv, { tabGhost[i] * dock.alpha }, capWin, { 1f + 0.1f * pressP.coerceIn(0f, 1.2f) }))
        }
    }

    private fun fullBarWidth(): Int = dock.width.coerceAtLeast(dp(56))
    private fun tabWidth(): Float = fullBarWidth() / tabCount.toFloat()
    private fun indicatorWidth(): Float = tabWidth() - dpf(8f)

    // ---- the capsule: spring physics (position, press and a little stretch while it moves)

    private var capX = 0f
    private var capV = 0f
    private var capTarget = 0f
    private var pressV = 0f
    private var pressTarget = 0f
    private var stretch = 0f
    private var capRunning = false
    private var capLastFrame = 0L
    private val capRect = RectF()
    private var capLayout = false

    private val capFrame = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val dt = if (capLastFrame == 0L) 1f / 120f
            else ((frameTimeNanos - capLastFrame) / 1e9f).coerceIn(0.001f, 1f / 30f)
            capLastFrame = frameTimeNanos
            stepCapsule(dt)
            updateTabVisuals()
            if (capsuleSettled()) {
                capX = capTarget
                capV = 0f
                pressP = pressTarget
                pressV = 0f
                stretch = 0f
                capRunning = false
                capLastFrame = 0L
                updateTabVisuals()
            } else {
                android.view.Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    private fun startCapsule() {
        if (capRunning) return
        capRunning = true
        capLastFrame = 0L
        android.view.Choreographer.getInstance().postFrameCallback(capFrame)
    }

    private fun capsuleSettled(): Boolean =
        abs(capX - capTarget) < 0.3f && abs(capV) < dpf(4f) &&
            abs(pressP - pressTarget) < 0.002f && abs(pressV) < 0.02f && stretch < 0.002f

    private fun stepCapsule(dt: Float) {
        // stiffer and almost without bounce while following the finger, softer when settling
        val kx = if (draggingTab) 1100f else 420f
        val zx = if (draggingTab) 0.92f else 0.74f
        val growing = pressTarget > pressP
        val kp = if (growing) 750f else 440f
        val zp = if (growing) 0.55f else 0.82f
        val n = 4
        val h = dt / n
        repeat(n) {
            val ax = -kx * (capX - capTarget) - 2f * zx * kotlin.math.sqrt(kx) * capV
            capV += ax * h
            capX += capV * h
            val ap = -kp * (pressP - pressTarget) - 2f * zp * kotlin.math.sqrt(kp) * pressV
            pressV += ap * h
            pressP += pressV * h
        }
        // stretch follows the speed, smoothed so it doesn't flicker
        val want = (abs(capV) / dpf(1400f)).coerceIn(0f, 1f)
        stretch += (want - stretch) * (1f - kotlin.math.exp(-dt * 18f))
        if (stretch < 0.001f && want == 0f) stretch = 0f
    }

    private fun tabCenter(i: Int): Float = tabWidth() * i + tabWidth() / 2f

    private fun clampCenter(x: Float): Float = x.coerceIn(tabCenter(0), tabCenter(tabCount - 1))

    private fun onTabTouch(ev: MotionEvent): Boolean {
        if (barCollapse > 0.5f) {
            if (ev.actionMasked == MotionEvent.ACTION_UP) setBarCollapsed(false)
            return true
        }
        val tw = tabWidth()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tabs.parent?.requestDisallowInterceptTouchEvent(true)
                touchDownX = ev.x
                draggingTab = false
                longPressed = false
                lastTickIndex = (ev.x / tw).toInt()
                // grows in place; it only travels once the finger moves
                pressTarget = 1f
                startCapsule()
                tabs.postDelayed(longPress, 480)
            }
            MotionEvent.ACTION_MOVE -> {
                if (longPressed) return true
                val dx = ev.x - touchDownX
                if (!draggingTab && abs(dx) > ViewConfiguration.get(this).scaledTouchSlop) {
                    draggingTab = true
                    tabs.removeCallbacks(longPress)
                }
                if (draggingTab) {
                    capTarget = clampCenter(ev.x)
                    startCapsule()
                }
            }
            MotionEvent.ACTION_UP -> {
                tabs.removeCallbacks(longPress)
                if (longPressed) {
                    longPressed = false
                    placeIndicator(true)
                    return true
                }
                val x = if (draggingTab) capTarget else ev.x
                val target = shown[(x / tw).toInt().coerceIn(0, tabCount - 1)]
                draggingTab = false
                pressTarget = 0f
                if (settingsPage != null) closeSettings()
                if (target != tab) {
                    haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    selectTab(target)
                } else {
                    placeIndicator(true)
                    if (abs(ev.x - touchDownX) <= ViewConfiguration.get(this).scaledTouchSlop) onTabReselected()
                }
                startCapsule()
            }
            MotionEvent.ACTION_CANCEL -> {
                tabs.removeCallbacks(longPress)
                draggingTab = false
                longPressed = false
                pressTarget = 0f
                placeIndicator(true)
            }
        }
        return true
    }

    /** Puts the capsule where the spring says (also before every frame: a layout pass resets it). */
    private fun layoutCapsule() {
        val p = pressP.coerceAtLeast(0f)
        val iw = indicatorWidth()
        val ih = dpf(46f)
        val barW = fullBarWidth()
        if (iw > 0f) {
            // pressed: a bit bigger, lifted off the bar like a drop; moving fast: longer and flatter
            val wf = 1f + 0.2f * p + 0.16f * stretch
            val hf = (1f + 0.34f * p - 0.1f * stretch).coerceAtMost(1.4f)
            var l = capX - iw * wf / 2f
            var r = capX + iw * wf / 2f
            // against the ends of the bar it squashes instead of poking out
            val out = dpf(2.5f) - dpf(7f) * p.coerceIn(0f, 1f)
            if (l < out) l = out
            if (r > barW - out) r = barW - out
            if (r - l < iw * 0.8f) r = l + iw * 0.8f
            // real bounds instead of scaling, so the rounded ends stay perfectly round
            val bar = tabIndicator.parent as View
            val cy = bar.height / 2f
            val hh = ih * hf / 2f
            capRect.set(l, cy - hh, r, cy + hh)
            tabIndicator.translationX = 0f
            tabIndicator.scaleX = 1f
            tabIndicator.scaleY = 1f
            capLayout = true
            tabIndicator.layout(Math.round(l), Math.round(cy - hh), Math.round(r), Math.round(cy + hh))
            capLayout = false
        }
    }

    /** Capsule size / glassiness and the tab icons under it. */
    private fun updateTabVisuals() {
        val p = pressP.coerceAtLeast(0f)
        layoutCapsule()
        val center = capX
        if (tabIndicator.width > 0) {
            tabIndicator.getLocationInWindow(capLocTmp)
            capWin.set(capLocTmp[0].toFloat(), capLocTmp[1].toFloat(),
                capLocTmp[0] + tabIndicator.width * tabIndicator.scaleX, capLocTmp[1] + tabIndicator.height * tabIndicator.scaleY)
        } else capWin.setEmpty()
        indicatorFrost?.alpha = (255 * (1f - p).coerceIn(0f, 1f)).toInt()
        indicatorGlass?.alpha = (255 * p.coerceIn(0f, 1f)).toInt()
        val tw = tabWidth()
        // a light tick each time the dragged capsule passes onto another tab
        if (draggingTab && tw > 0f) {
            val idx = (center / tw).toInt().coerceIn(0, tabCount - 1)
            if (idx != lastTickIndex) {
                lastTickIndex = idx
                haptic()
            }
        }
        val text = Glass.textColor(this)
        val night = Glass.isNight(this)
        val glowColor = if (night) Color.WHITE else Color.argb(255, 40, 44, 52)
        val dim = ColorUtils.setAlphaComponent(text, 150)
        tabViews.forEachIndexed { i, v ->
            val tc = tw * i + tw / 2f
            val near = (1f - abs(tc - center) / tw).coerceIn(0f, 1f)
            val s = 1f + 0.16f * p.coerceIn(0f, 1.2f) * near
            v.scaleX = s
            v.scaleY = s
            // glow follows the capsule (at rest that is exactly the selected tab)
            val col = ColorUtils.blendARGB(dim, glowColor, near)
            val iv = tabIconViews[i]
            val halo = tabHalos[i]
            // under the pressed glass the icon is shown by its magnified copy (ghost layer);
            // the real one is cut away exactly where the capsule covers it
            val g = if (p > 0.01f) 1f else 0f
            tabGhost[i] = g
            GhostLayer.cutUnder(iv, capWin, g > 0f)
            if (halo.clipBounds != null) halo.clipBounds = null
            iv.setColorFilter(col)
            halo.setColorFilter(glowColor)
            halo.alpha = near * (if (night) 0.95f else 0.45f)
            val m = if (g > 0f) 1f + 0.1f * pressP.coerceIn(0f, 1.2f) else 1f
            halo.scaleX = 1.12f * m
            halo.scaleY = 1.12f * m
            halo.translationX = (tc - center) * (m - 1f) / s
        }
        // the bar's frost gets a hole under the clear glass capsule
        if (p > 0.01f) {
            tabBarBg?.setHole(capRect, capRect.height() / 2f, p.coerceIn(0f, 1f))
        } else {
            tabBarBg?.setHole(null, 0f)
        }
        if (::ghosts.isInitialized) ghosts.invalidate()
        root.invalidate()
    }

    private fun placeIndicator(animate: Boolean) {
        if (dock.width == 0) return
        val lp = tabIndicator.layoutParams
        val iw = indicatorWidth().toInt()
        if (lp.width != iw) {
            lp.width = iw
            tabIndicator.layoutParams = lp
        }
        capTarget = tabCenter(indexOf(tab))
        if (!animate || capX == 0f) {
            capX = capTarget
            capV = 0f
            if (!capRunning) {
                updateTabVisuals()
                return
            }
        }
        startCapsule()
    }

    // ---- collapsing on scroll (like Lucent: the bar shrinks to a glass circle with the tab's icon)

    private fun collapseOnScroll(dy: Float, top: Boolean) {
        if (pressP > 0.05f || !settings.collapseBar || imeBottom > 0 || mode[tab.ordinal] == MODE_REELS) return
        if (top) setBarCollapsed(false)
        else if (dy > dp(4)) setBarCollapsed(true)
        else if (dy < -dp(4)) setBarCollapsed(false)
    }

    private fun setBarCollapsed(collapsed: Boolean) {
        val target = if (collapsed) 1f else 0f
        if (collapseTarget == target && (collapseAnim?.isRunning == true || barCollapse == target)) return
        collapseTarget = target
        collapseAnim?.cancel()
        collapseAnim = ValueAnimator.ofFloat(barCollapse, target).apply {
            duration = 420L
            interpolator = OvershootInterpolator(0.9f)
            addUpdateListener {
                barCollapse = it.animatedValue as Float
                applyDockLayout()
            }
            start()
        }
    }

    private fun applyDockLayout() {
        if (dock.width == 0) return
        val full = fullBarWidth()
        val small = dp(56)
        val c = barCollapse
        val w = (full + (small - full) * c).toInt().coerceAtLeast(small / 2)
        val lp = tabBar.layoutParams
        if (lp.width != w) {
            lp.width = w
            tabBar.layoutParams = lp
        }
        val tl = tabs.layoutParams
        if (tl.width != full) {
            tl.width = full
            tabs.layoutParams = tl
        }
        tabs.clipBounds = Rect(0, 0, w, dock.height)
        val fade = (1f - c * 1.8f).coerceIn(0f, 1f)
        tabs.alpha = fade
        tabIndicator.alpha = fade
        collapsedIcon.alpha = ((c - 0.45f) / 0.55f).coerceIn(0f, 1f)
        collapsedIcon.visibility = if (c > 0.3f) View.VISIBLE else View.GONE
        root.invalidate()
    }

    // ---- switching pages

    private fun selectTab(t: Tab, animate: Boolean = true) {
        val old = tab
        tab = t
        placeIndicator(animate)
        collapsedIcon.setImageResource(t.icon)
        collapsedIcon.setColorFilter(Glass.textColor(this))
        val w = webFor(t)
        val to = refreshers[t.ordinal] ?: return
        // signed in on another tab since this page was loaded: load it again, now signed in
        if (!loadedSignedIn[t.ordinal] && signedIn()) {
            loadedSignedIn[t.ordinal] = true
            w.loadUrl(urlFor(t))
        }
        w.onResume()
        val from = refreshers[old.ordinal]
        if (from != null && from !== to) {
            webs[old.ordinal]?.evaluateJavascript(WebScript.PAUSE_MEDIA, null)
            if (animate) crossfade(from, to, if (indexOf(t) > indexOf(old)) 1 else -1)
            else {
                from.visibility = View.GONE
                webs[old.ordinal]?.onPause()
            }
        }
        for ((i, srl) in refreshers.withIndex()) {
            if (srl == null || srl === to || srl === from) continue
            srl.visibility = View.GONE
            webs[i]?.onPause()
        }
        to.visibility = View.VISIBLE
        if (!animate || from == null || from === to) to.alpha = 1f
        setBarCollapsed(false)
        updateDock()
        updateTabVisuals()
    }

    /** Page switch: the old page slides, shrinks a touch and fades out, the new one comes in. */
    private fun crossfade(from: View, to: View, dir: Int) {
        val shift = dpf(40f) * dir
        from.animate().cancel()
        to.animate().cancel()
        from.visibility = View.VISIBLE
        from.alpha = 1f
        from.translationX = 0f
        from.animate().alpha(0f).translationX(-shift).scaleX(0.97f).scaleY(0.97f).setDuration(200)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                from.translationX = 0f
                from.scaleX = 1f
                from.scaleY = 1f
                from.alpha = 1f
                if (refreshers[tab.ordinal] !== from) {
                    from.visibility = View.GONE
                    ((from as? ViewGroup)?.getChildAt(0) as? WebView)?.onPause()
                }
            }.start()
        to.alpha = 0f
        to.translationX = shift
        to.scaleX = 0.98f
        to.scaleY = 0.98f
        to.visibility = View.VISIBLE
        to.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f).setDuration(320).setStartDelay(50)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .setUpdateListener { root.invalidate() }
            .start()
    }

    /** Tapping the current tab again: back to the top, or reload when already there. */
    private fun onTabReselected() {
        val w = webs[tab.ordinal] ?: return
        w.evaluateJavascript(WebScript.SCROLL_TOP) { r ->
            if (r == null || r.trim('"') == "0") {
                refreshers[tab.ordinal]?.isRefreshing = true
                w.reload()
            }
        }
    }

    // ================================================================ insets

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            statusTop = sys.top
            navBottom = sys.bottom
            val imeNow = if (ime.bottom > sys.bottom) ime.bottom else 0
            imeBottom = imeNow
            val dockLp = dock.layoutParams as FrameLayout.LayoutParams
            dockLp.bottomMargin = navBottom + dp(12)
            dock.layoutParams = dockLp
            settingsPage?.applyInsets(statusTop, navBottom + dp(12) + dp(56) + dp(24))
            // keyboard open (e.g. writing a message): the page shrinks above it, the bar steps aside
            content.setPadding(0, 0, 0, imeBottom)
            updateDock()
            pushInsetsToPages()
            insets
        }
    }

    companion object {
        private const val KEY_PROFILE = "profile_path"
        private const val MODE_NORMAL = 0
        private const val MODE_REELS = 1
        private const val MODE_FULL = 2
    }
}
