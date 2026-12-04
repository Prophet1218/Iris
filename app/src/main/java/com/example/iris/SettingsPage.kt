package com.example.iris

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.iris.Settings.Companion.t

/**
 * The settings page: grouped cards (glass, bar, content, icon), with the glass switches and
 * slider. It sits inside the refracted content, so the glass bar floats over it like over the feed.
 */
@SuppressLint("ViewConstructor")
class SettingsPage(
    context: Context,
    private val settings: Settings,
    private val host: Host
) : FrameLayout(context) {

    interface Host {
        fun onGlassChanged()
        fun onBarChanged()
        fun onContentChanged()
        fun onIconChanged(key: String)
        fun onClose()
        fun tick()
    }

    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val night = Glass.isNight(context)
    private val text = Glass.textColor(context)
    private val muted = if (night) Color.argb(140, 255, 255, 255) else Color.argb(140, 20, 22, 28)
    private val cardColor = if (night) Color.rgb(24, 24, 27) else Color.rgb(242, 242, 247)

    val scroll = ScrollView(context)
    private val column = LinearLayout(context)
    private val title = TextView(context)
    val back = FrameLayout(context)

    init {
        setBackgroundColor(context.getColor(R.color.app_bg))
        isClickable = true
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.clipToPadding = false
        column.orientation = LinearLayout.VERTICAL
        scroll.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        title.text = t("Beállítások", "Settings")
        title.setTextColor(text)
        title.textSize = 32f
        title.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        column.addView(title, LinearLayout.LayoutParams(-1, -2).apply {
            marginStart = dp(22)
            bottomMargin = dp(8)
        })

        // round glass back button (its lens is set by the activity)
        val bi = ImageView(context)
        bi.setImageResource(R.drawable.ic_back)
        bi.setColorFilter(text)
        back.addView(bi, LayoutParams(dp(24), dp(24), Gravity.CENTER))
        back.contentDescription = t("Vissza", "Back")
        back.setOnClickListener { host.onClose() }
        addView(back, LayoutParams(dp(44), dp(44)).apply { marginStart = dp(14) })

        build()
    }

    fun applySkin(lens: Boolean) {
        back.background = Glass.skin(context, null, lens)
    }

    fun applyInsets(top: Int, bottom: Int) {
        (back.layoutParams as LayoutParams).topMargin = top + dp(8)
        back.requestLayout()
        scroll.setPadding(0, top + dp(64), 0, bottom)
    }

    private fun build() {
        group(t("Üveg", "Glass"), listOf(
            switchRow(t("Színszórás", "Colour dispersion"), t("Szivárványos szél a fénytörésnél", "Rainbow fringe where the glass bends light"),
                settings.dispersion) { settings.dispersion = it; host.onGlassChanged() },
            sliderRow(t("Fénytörés erőssége", "Refraction strength"), settings.refraction / 100f,
                { "${(it * 100).toInt()}%" }) { settings.refraction = (it * 100).toInt(); host.onGlassChanged() },
            switchRow(t("Átlátszóság csökkentése", "Reduce transparency"), t("Tömör sáv üveg helyett", "Solid bar instead of glass"),
                settings.reduceTransparency) { settings.reduceTransparency = it; host.onGlassChanged() }
        ))
        group(t("Sáv és érzet", "Bar and feel"), listOf(
            switchRow(t("Összehúzódás görgetéskor", "Collapse on scroll"), null, settings.collapseBar) {
                settings.collapseBar = it
                host.onBarChanged()
            },
            switchRow(t("Rezgés", "Haptics"), t("Fülváltásnál és a kapszula húzásakor", "When switching tabs and dragging the capsule"),
                settings.haptics) { settings.haptics = it }
        ))
        group(t("Feed", "Feed"), listOf(
            switchRow(t("Hirdetések elrejtése", "Hide ads"), null, settings.hideAds) { settings.hideAds = it; host.onContentChanged() },
            switchRow(t("Javasolt posztok elrejtése", "Hide suggested posts"), t("Akiket nem követsz", "From accounts you don't follow"),
                settings.hideSuggestedPosts) { settings.hideSuggestedPosts = it; host.onContentChanged() },
            switchRow(t("„Javasolt neked” sávok elrejtése", "Hide “Suggested for you” rows"), null, settings.hideSuggestionRows) {
                settings.hideSuggestionRows = it; host.onContentChanged()
            },
            switchRow(t("Threads-ajánlók elrejtése", "Hide Threads promos"), null, settings.hideThreads) {
                settings.hideThreads = it; host.onContentChanged()
            },
            switchRow(t("Reels teljes elrejtése", "Hide Reels completely"), t("A fül és a feedben lévő Reelsek is", "The tab and Reels in the feed"),
                settings.hideReels) { settings.hideReels = it; host.onContentChanged(); host.onBarChanged() }
        ))
        group(t("Megjelenés", "Look"), listOf(
            switchRow(t("AMOLED fekete", "AMOLED black"), t("Sötét módban teljesen fekete háttér", "Pure black background in dark mode"),
                settings.amoled) { settings.amoled = it; host.onContentChanged() },
            switchRow(t("Lekerekített képek", "Rounded pictures"), null, settings.roundMedia) { settings.roundMedia = it; host.onContentChanged() },
            choiceRow(t("Betűtípus", "Font"), listOf(
                "default" to t("Instagram", "Instagram"), "system" to t("Rendszer", "System"),
                "condensed" to t("Keskeny", "Condensed"), "serif" to "Serif", "mono" to "Mono"
            ), settings.font) { settings.font = it; host.onContentChanged() },
            choiceRow(t("Tartalom mérete", "Content size"), listOf(
                "90" to t("Sűrű", "Dense"), "100" to t("Normál", "Normal"), "110" to t("Nagy", "Large")
            ), settings.zoom.toString()) { settings.zoom = it.toInt(); host.onContentChanged() }
        ))
        group(t("Videók és mentés", "Videos and saving"), listOf(
            switchRow(t("Mentés hosszú nyomással", "Save with a long press"), t("Képek és videók mentése a galériába", "Save pictures and videos to the gallery"),
                settings.saveMedia) { settings.saveMedia = it; host.onContentChanged() },
            switchRow(t("Automatikus lejátszás", "Autoplay"), t("Kikapcsolva csak koppintásra indul a videó", "Off: videos only start when tapped"),
                settings.autoplay) { settings.autoplay = it; host.onContentChanged() },
            switchRow(t("Némítva induló videók", "Start videos muted"), null, settings.startMuted) {
                settings.startMuted = it; host.onContentChanged()
            }
        ))
        group(t("Ikon", "Icon"), listOf(iconRow()))

        val ver = TextView(context)
        ver.text = "Iris ${BuildConfig.VERSION_NAME}"
        ver.setTextColor(muted)
        ver.textSize = 13f
        ver.gravity = Gravity.CENTER
        column.addView(ver, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18); bottomMargin = dp(12) })
    }

    private fun group(name: String, rows: List<View>) {
        val h = TextView(context)
        h.text = name.uppercase()
        h.setTextColor(muted)
        h.textSize = 13f
        h.letterSpacing = 0.04f
        column.addView(h, LinearLayout.LayoutParams(-1, -2).apply {
            marginStart = dp(32)
            topMargin = dp(18)
            bottomMargin = dp(6)
        })
        val card = LinearLayout(context)
        card.orientation = LinearLayout.VERTICAL
        card.background = GradientDrawable().apply {
            cornerRadius = 22 * d
            setColor(cardColor)
        }
        rows.forEachIndexed { i, r ->
            if (i > 0) {
                val sep = View(context)
                sep.setBackgroundColor(if (night) Color.argb(30, 255, 255, 255) else Color.argb(22, 0, 0, 0))
                card.addView(sep, LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(18) })
            }
            card.addView(r)
        }
        column.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
            marginStart = dp(16)
            marginEnd = dp(16)
        })
    }

    private fun labels(title: String, sub: String?): LinearLayout {
        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        val tv = TextView(context)
        tv.text = title
        tv.setTextColor(text)
        tv.textSize = 16f
        box.addView(tv)
        if (sub != null) {
            val sv = TextView(context)
            sv.text = sub
            sv.setTextColor(muted)
            sv.textSize = 13f
            box.addView(sv)
        }
        return box
    }

    private fun switchRow(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(18), dp(10), dp(10), dp(10))
        row.addView(labels(title, sub), LinearLayout.LayoutParams(0, -2, 1f))
        val sw = GlassSwitch(context)
        sw.setChecked(value)
        sw.onChange = {
            host.tick()
            onChange(it)
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggleByUser() }
        return row
    }

    private fun sliderRow(title: String, value: Float, label: (Float) -> String, onRelease: (Float) -> Unit): View {
        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(18), dp(12), dp(18), dp(6))
        val top = LinearLayout(context)
        top.orientation = LinearLayout.HORIZONTAL
        top.addView(labels(title, null), LinearLayout.LayoutParams(0, -2, 1f))
        val v = TextView(context)
        v.setTextColor(muted)
        v.textSize = 15f
        v.text = label(value)
        top.addView(v)
        box.addView(top)
        val s = GlassSlider(context)
        s.value = value
        s.onChange = { v.text = label(it) }
        s.onRelease = {
            host.tick()
            onRelease(it)
        }
        box.addView(s, LinearLayout.LayoutParams(-1, -2))
        return box
    }

    private fun chip(label: String, selected: Boolean): TextView {
        val c = TextView(context)
        c.text = label
        c.textSize = 14f
        c.gravity = Gravity.CENTER
        c.setPadding(dp(14), dp(7), dp(14), dp(7))
        styleChip(c, selected)
        return c
    }

    private fun styleChip(c: TextView, selected: Boolean) {
        c.setTextColor(if (selected) Color.WHITE else text)
        c.background = GradientDrawable().apply {
            cornerRadius = 100 * d
            setColor(
                if (selected) 0xFF0A84FF.toInt()
                else if (night) Color.argb(36, 255, 255, 255) else Color.argb(14, 0, 0, 0)
            )
        }
    }

    private fun choiceRow(title: String, options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit): View {
        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, dp(12), 0, dp(12))
        box.addView(labels(title, null), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(18) })
        val hs = HorizontalScrollView(context)
        hs.isHorizontalScrollBarEnabled = false
        hs.overScrollMode = View.OVER_SCROLL_NEVER
        val chips = LinearLayout(context)
        chips.orientation = LinearLayout.HORIZONTAL
        chips.setPadding(dp(14), dp(8), dp(14), 0)
        val views = ArrayList<TextView>()
        options.forEach { (key, label) ->
            val c = chip(label, key == current)
            views.add(c)
            c.setOnClickListener {
                host.tick()
                views.forEachIndexed { i, v -> styleChip(v, options[i].first == key) }
                onPick(key)
            }
            chips.addView(c, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        hs.addView(chips)
        box.addView(hs)
        return box
    }

    private fun iconRow(): View {
        val hs = HorizontalScrollView(context)
        hs.isHorizontalScrollBarEnabled = false
        hs.overScrollMode = View.OVER_SCROLL_NEVER
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(dp(14), dp(14), dp(14), dp(14))
        val rings = ArrayList<FrameLayout>()
        AppIcons.all.forEach { (key, res, name) ->
            val item = LinearLayout(context)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER_HORIZONTAL
            val ring = FrameLayout(context)
            ring.setPadding(dp(3), dp(3), dp(3), dp(3))
            val iv = ImageView(context)
            iv.setImageResource(res)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            iv.clipToOutline = true
            ring.addView(iv, LayoutParams(dp(54), dp(54)))
            rings.add(ring)
            item.addView(ring)
            val tv = TextView(context)
            tv.text = name.split('|').let { if (it.size > 1 && !Settings.hu()) it[1] else it[0] }
            tv.setTextColor(muted)
            tv.textSize = 12f
            item.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
            item.setOnClickListener {
                host.tick()
                rings.forEachIndexed { i, r -> styleRing(r, AppIcons.all[i].first == key) }
                host.onIconChanged(key)
            }
            row.addView(item, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        }
        rings.forEachIndexed { i, r -> styleRing(r, AppIcons.all[i].first == settings.icon) }
        hs.addView(row)
        return hs
    }

    private fun styleRing(r: FrameLayout, selected: Boolean) {
        r.background = if (selected) GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setStroke((2.5f * d).toInt(), 0xFF0A84FF.toInt())
        } else null
    }
}
