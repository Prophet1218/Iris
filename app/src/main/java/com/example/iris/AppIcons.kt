package com.example.iris

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Selectable launcher icons: each one is an activity-alias in the manifest. */
object AppIcons {
    const val DEFAULT = "gradient"

    val all = listOf(
        Triple("gradient", R.mipmap.ic_gradient, "Instagram"),
        Triple("blue", R.mipmap.ic_blue, "Kék|Blue"),
        Triple("purple", R.mipmap.ic_purple, "Lila|Purple"),
        Triple("graphite", R.mipmap.ic_graphite, "Grafit|Graphite"),
        Triple("sunset", R.mipmap.ic_sunset, "Naplemente|Sunset")
    )

    private fun alias(ctx: Context, key: String) =
        ComponentName(ctx, ctx.packageName + ".Icon" + key.replaceFirstChar { it.uppercase() })

    fun apply(ctx: Context, key: String) {
        val pm = ctx.packageManager
        // the new one first, so there is never a moment without a launcher icon
        pm.setComponentEnabledSetting(alias(ctx, key), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for ((k, _, _) in all) {
            if (k == key) continue
            pm.setComponentEnabledSetting(alias(ctx, k), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
