package com.example.iris

import android.content.Context
import java.util.Locale

/** All settings of the app, stored on the phone. */
class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun b(key: String, def: Boolean) = p.getBoolean(key, def)
    private fun setB(key: String, v: Boolean) = p.edit().putBoolean(key, v).apply()

    // glass
    var dispersion: Boolean
        get() = b("dispersion", false)
        set(v) = setB("dispersion", v)
    var refraction: Int
        get() = p.getInt("refraction", 100)
        set(v) = p.edit().putInt("refraction", v).apply()
    var reduceTransparency: Boolean
        get() = b("reduce_transparency", false)
        set(v) = setB("reduce_transparency", v)

    // bar and feel
    var collapseBar: Boolean
        get() = b("collapse_bar", true)
        set(v) = setB("collapse_bar", v)
    var haptics: Boolean
        get() = b("haptics", true)
        set(v) = setB("haptics", v)

    // content
    var hideAds: Boolean
        get() = b("hide_ads", true)
        set(v) = setB("hide_ads", v)
    var hideSuggestedPosts: Boolean
        get() = b("hide_suggested", true)
        set(v) = setB("hide_suggested", v)
    var hideSuggestionRows: Boolean
        get() = b("hide_rows", true)
        set(v) = setB("hide_rows", v)
    var hideThreads: Boolean
        get() = b("hide_threads", true)
        set(v) = setB("hide_threads", v)
    var hideReels: Boolean
        get() = b("hide_reels", false)
        set(v) = setB("hide_reels", v)
    var amoled: Boolean
        get() = b("amoled", true)
        set(v) = setB("amoled", v)
    var roundMedia: Boolean
        get() = b("round_media", true)
        set(v) = setB("round_media", v)
    /** default, system, serif, condensed, mono */
    var font: String
        get() = p.getString("font", "default") ?: "default"
        set(v) = p.edit().putString("font", v).apply()
    /** Content size in percent: 90, 100 or 110. */
    var zoom: Int
        get() = p.getInt("zoom", 100)
        set(v) = p.edit().putInt("zoom", v).apply()
    var saveMedia: Boolean
        get() = b("save_media", true)
        set(v) = setB("save_media", v)
    var autoplay: Boolean
        get() = b("autoplay", true)
        set(v) = setB("autoplay", v)
    var startMuted: Boolean
        get() = b("start_muted", false)
        set(v) = setB("start_muted", v)

    var icon: String
        get() = p.getString("icon", AppIcons.DEFAULT) ?: AppIcons.DEFAULT
        set(v) = p.edit().putString("icon", v).apply()

    companion object {
        /** Hungarian on a Hungarian phone, English otherwise. */
        fun hu(): Boolean = Locale.getDefault().language == "hu"
        fun t(hu: String, en: String): String = if (hu()) hu else en
    }
}
