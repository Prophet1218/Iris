package com.example.iris

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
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
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlin.math.abs

/**
 * Iris: Instagram in its own app. Each tab is a page of instagram.com (kept alive, so switching
 * is instant); the site's own bottom bar is hidden and replaced by the shared liquid glass tab bar
 * of the other apps (Lucent's glass: lens, spring capsule, magnifying drop, glowing active icon).
 */
class MainActivity : AppCompatActivity() {

    private enum class Tab(val path: String?, val icon: Int, val label: Int) {
        HOME("/", R.drawable.ic_home, R.string.tab_home),
        REELS("/reels/", R.drawable.ic_reels, R.string.tab_reels),
        MESSAGES("/direct/inbox/", R.drawable.ic_send, R.string.tab_messages),
        SEARCH("/explore/", R.drawable.ic_search, R.string.tab_search),
        PROFILE(null, R.drawable.ic_person, R.string.tab_profile)
    }

    private val tabCount = Tab.values().size

    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var dock: FrameLayout
    private lateinit var tabBar: FrameLayout
    private lateinit var tabIndicator: View
    private lateinit var tabs: LinearLayout
    private lateinit var ghosts: GhostLayer

    private val webs = arrayOfNulls<WebView>(tabCount)
    /** Whether the page was loaded while signed in (if not, it's reloaded after signing in). */
    private val loadedSignedIn = BooleanArray(tabCount)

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
    private val tabGhost = FloatArray(Tab.values().size)
    private val capWin = RectF()
    private val capLocTmp = IntArray(2)

    // pressed / dragged glass capsule
    private var pressP = 0f
    private var touchDownX = 0f
    private var draggingTab = false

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
        buildViews()
        setupGlass()
        setupTabs()
        setupGhosts()
        setupInsets()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val w = webs[tab.ordinal]
                when {
                    w != null && w.canGoBack() -> w.goBack()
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
        // light / dark switch: new glass skins and icon colours
        root.setBackgroundColor(getColor(R.color.app_bg))
        applySkins()
        applyBars()
        updateTabVisuals()
    }

    // ================================================================ views

    private fun buildViews() {
        root = FrameLayout(this).apply {
            clipChildren = false
            setBackgroundColor(getColor(R.color.app_bg))
        }
        // everything the glass refracts
        content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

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
        dock.addView(tabBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tabIndicator = View(this)
        tabBar.addView(tabIndicator, FrameLayout.LayoutParams(0, dp(46), Gravity.CENTER_VERTICAL))
        tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabBar.addView(tabs, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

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

    private fun bottomCss(): Int =
        if (imeBottom > 0) 0 else ((navBottom + dp(12) + dp(56) + dp(16)) / density).toInt()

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

    private inner class Bridge {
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
    }

    private val bridge = Bridge()

    @SuppressLint("SetJavaScriptEnabled")
    private fun webFor(t: Tab): WebView {
        webs[t.ordinal]?.let { return it }
        val w = WebView(this)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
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
        w.addJavascriptInterface(bridge, "IrisBridge")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(w, WebScript.build(bottomCss()), setOf("https://www.instagram.com"))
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

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(WebScript.build(bottomCss()), null)
                if (signedIn()) loadedSignedIn[t.ordinal] = true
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
        // the page starts under the status bar; it runs down behind the glass bar
        content.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            topMargin = statusTop
        })
        webs[t.ordinal] = w
        loadedSignedIn[t.ordinal] = signedIn()
        w.loadUrl(urlFor(t))
        return w
    }

    private fun pushInsetsToPages() {
        val js = WebScript.build(bottomCss())
        for (w in webs) {
            if (w == null) continue
            val lp = w.layoutParams as FrameLayout.LayoutParams
            if (lp.topMargin != statusTop) {
                lp.topMargin = statusTop
                w.layoutParams = lp
            }
            w.evaluateJavascript(js, null)
        }
    }

    // ================================================================ glass

    private fun setupGlass() {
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

    private fun slot(l: LensEffect, index: Int, v: View, radius: Float?) {
        if (v.visibility != View.VISIBLE || v.alpha < 0.02f || v.width == 0) {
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
        l.setSlot(index, tmp.left, tmp.top, tmp.right, tmp.bottom, r, dpf(2f), a.coerceIn(0f, 1f), 0f)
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
        l.apply()
    }

    // ================================================================ tabs

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTabs() {
        Tab.values().forEachIndexed { i, t ->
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
        tabs.setOnTouchListener { _, ev -> onTabTouch(ev) }
        // a layout pass of the bar puts the capsule back to its plain size: re-apply ours at once
        tabIndicator.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!capLayout) layoutCapsule()
        }
        dock.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol) dock.post { placeIndicator(false) }
        }
    }

    private fun setupGhosts() {
        ghosts = GhostLayer(this)
        root.addView(ghosts, root.indexOfChild(dock) + 1,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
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
        val tw = tabWidth()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tabs.parent?.requestDisallowInterceptTouchEvent(true)
                touchDownX = ev.x
                draggingTab = false
                // grows in place; it only travels once the finger moves
                pressTarget = 1f
                startCapsule()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - touchDownX
                if (!draggingTab && abs(dx) > ViewConfiguration.get(this).scaledTouchSlop) draggingTab = true
                if (draggingTab) {
                    capTarget = clampCenter(ev.x)
                    startCapsule()
                }
            }
            MotionEvent.ACTION_UP -> {
                val x = if (draggingTab) capTarget else ev.x
                val target = Tab.values()[(x / tw).toInt().coerceIn(0, tabCount - 1)]
                draggingTab = false
                pressTarget = 0f
                if (target != tab) {
                    selectTab(target)
                } else {
                    placeIndicator(true)
                    if (abs(ev.x - touchDownX) <= ViewConfiguration.get(this).scaledTouchSlop) onTabReselected()
                }
                startCapsule()
            }
            MotionEvent.ACTION_CANCEL -> {
                draggingTab = false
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
        capTarget = tabCenter(tab.ordinal)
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

    private fun selectTab(t: Tab, animate: Boolean = true) {
        val old = tab
        tab = t
        placeIndicator(animate)
        val to = webFor(t)
        // signed in on another tab since this page was loaded: load it again, now signed in
        if (!loadedSignedIn[t.ordinal] && signedIn()) {
            loadedSignedIn[t.ordinal] = true
            to.loadUrl(urlFor(t))
        }
        to.onResume()
        val from = webs[old.ordinal]
        if (from != null && from !== to) {
            from.evaluateJavascript(WebScript.PAUSE_MEDIA, null)
            if (animate) crossfade(from, to, if (t.ordinal > old.ordinal) 1 else -1)
            else {
                from.visibility = View.GONE
                from.onPause()
            }
        }
        for ((i, w) in webs.withIndex()) {
            if (w == null || w === to || w === from) continue
            w.visibility = View.GONE
            if (i != t.ordinal) w.onPause()
        }
        to.visibility = View.VISIBLE
        if (!animate || from == null || from === to) to.alpha = 1f
        updateTabVisuals()
    }

    /** Page switch: the old page slides and fades out, the new one in. */
    private fun crossfade(from: View, to: View, dir: Int) {
        val shift = dpf(36f) * dir
        from.animate().cancel()
        to.animate().cancel()
        from.visibility = View.VISIBLE
        from.alpha = 1f
        from.translationX = 0f
        from.animate().alpha(0f).translationX(-shift).setDuration(200)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                from.translationX = 0f
                from.alpha = 1f
                if (webs[tab.ordinal] !== from) {
                    from.visibility = View.GONE
                    (from as? WebView)?.onPause()
                }
            }.start()
        to.alpha = 0f
        to.translationX = shift
        to.visibility = View.VISIBLE
        to.animate().alpha(1f).translationX(0f).setDuration(300).setStartDelay(60)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .setUpdateListener { root.invalidate() }
            .start()
    }

    /** Tapping the current tab again: back to the top, or reload when already there. */
    private fun onTabReselected() {
        val w = webs[tab.ordinal] ?: return
        w.evaluateJavascript(WebScript.SCROLL_TOP) { r ->
            if (r == null || r.trim('"') == "0") w.loadUrl(urlFor(tab))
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
            val imeChanged = (imeNow > 0) != (imeBottom > 0)
            imeBottom = imeNow
            val dockLp = dock.layoutParams as FrameLayout.LayoutParams
            dockLp.bottomMargin = navBottom + dp(12)
            dock.layoutParams = dockLp
            // keyboard open (e.g. writing a message): the page shrinks above it, the bar steps aside
            content.setPadding(0, 0, 0, imeBottom)
            if (imeChanged) {
                dock.animate().cancel()
                if (imeBottom > 0) {
                    dock.animate().alpha(0f).setDuration(120).withEndAction { dock.visibility = View.GONE }.start()
                } else {
                    dock.visibility = View.VISIBLE
                    dock.animate().alpha(1f).setDuration(200).start()
                }
            }
            pushInsetsToPages()
            insets
        }
    }

    companion object {
        private const val KEY_PROFILE = "profile_path"
    }
}
