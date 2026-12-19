package com.kaushal.vmsoundbooster.ui

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import com.google.android.material.color.DynamicColors
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.core.BoostController

/**
 * UI Engine v2.0 Theme & Accent Scheme Manager:
 * 6 + 1 Dynamic (Material You) schemes + separate AMOLED Pure Black toggle.
 */
object ThemeEngine {

    data class Scheme(
        val key: String,
        val labelRes: Int,
        val primaryPreview: Int,
        val containerPreview: Int
    )

    val SCHEMES = listOf(
        Scheme("dynamic", R.string.scheme_dynamic, Color.parseColor("#6750A4"), Color.parseColor("#E8DEF8")),
        Scheme("blue", R.string.scheme_blue, Color.parseColor("#1A5FB4"), Color.parseColor("#A8C7FA")),
        Scheme("teal", R.string.scheme_teal, Color.parseColor("#006A6A"), Color.parseColor("#4CDAD9")),
        Scheme("green", R.string.scheme_green, Color.parseColor("#2E6C30"), Color.parseColor("#95D790")),
        Scheme("purple", R.string.scheme_purple, Color.parseColor("#6750A4"), Color.parseColor("#D0BCFF")),
        Scheme("saffron", R.string.scheme_saffron, Color.parseColor("#A04E00"), Color.parseColor("#FFB77C")),
        Scheme("rose", R.string.scheme_rose, Color.parseColor("#B3265E"), Color.parseColor("#FFB1C8"))
    )

    fun apply(activity: Activity) {
        val s = BoostController.current
        if (s.accentScheme == "dynamic" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            DynamicColors.applyToActivityIfAvailable(activity)
        } else {
            val overlay = when (s.accentScheme) {
                "blue" -> R.style.ThemeOverlay_VMSB_Blue
                "teal" -> R.style.ThemeOverlay_VMSB_Teal
                "green" -> R.style.ThemeOverlay_VMSB_Green
                "purple" -> R.style.ThemeOverlay_VMSB_Purple
                "rose" -> R.style.ThemeOverlay_VMSB_Rose
                else -> R.style.ThemeOverlay_VMSB_Saffron
            }
            activity.theme.applyStyle(overlay, true)
        }

        val isNight = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (s.amoled && isNight) {
            activity.theme.applyStyle(R.style.ThemeOverlay_VMSB_Amoled, true)
            activity.window.statusBarColor = Color.BLACK
            activity.window.navigationBarColor = Color.BLACK
        }
    }

    /** Wraps a Service/Overlay Context with the user's exact active theme, 6+1 Dynamic accent, and AMOLED Pure Black. */
    fun wrapContext(base: android.content.Context): android.content.Context {
        val s = BoostController.current
        val nightMode = when (s.theme) {
            "light" -> android.content.res.Configuration.UI_MODE_NIGHT_NO
            "dark" -> android.content.res.Configuration.UI_MODE_NIGHT_YES
            else -> base.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        }
        val cfg = android.content.res.Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        }
        val themedBase = android.view.ContextThemeWrapper(base.createConfigurationContext(cfg), R.style.Theme_VMSB)
        val wrapped = if (s.accentScheme == "dynamic" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            DynamicColors.wrapContextIfAvailable(themedBase)
        } else {
            val overlay = when (s.accentScheme) {
                "blue" -> R.style.ThemeOverlay_VMSB_Blue
                "teal" -> R.style.ThemeOverlay_VMSB_Teal
                "green" -> R.style.ThemeOverlay_VMSB_Green
                "purple" -> R.style.ThemeOverlay_VMSB_Purple
                "rose" -> R.style.ThemeOverlay_VMSB_Rose
                else -> R.style.ThemeOverlay_VMSB_Saffron
            }
            themedBase.theme.applyStyle(overlay, true)
            themedBase
        }
        val isNight = nightMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
        if (s.amoled && isNight) {
            wrapped.theme.applyStyle(R.style.ThemeOverlay_VMSB_Amoled, true)
        }
        return wrapped
    }
}