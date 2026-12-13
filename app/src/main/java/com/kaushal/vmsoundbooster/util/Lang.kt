package com.kaushal.vmsoundbooster.util

import android.content.Context
import android.content.res.Configuration
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.ActiveMethod
import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.OutputType
import com.kaushal.vmsoundbooster.data.PresetEntity
import com.kaushal.vmsoundbooster.data.Repository
import com.kaushal.vmsoundbooster.data.SettingsStore
import java.util.Locale

/** In-app language override (Hindi default). Every surface (screens, notification, widget, tile) uses it. */
object Lang {
    fun wrap(base: Context): Context {
        val lang = try { SettingsStore.get(base).current.language } catch (t: Throwable) { "hi" }
        val locale = Locale(if (lang == "en") "en" else "hi", "IN")
        Locale.setDefault(locale)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(locale)
        cfg.setLayoutDirection(locale)
        return base.createConfigurationContext(cfg)
    }

    fun presetName(c: Context, p: PresetEntity?): String {
        if (p == null) return c.getString(R.string.preset_none)
        if (p.name.isNotBlank()) return p.name
        return c.getString(when (p.defaultKey) {
            Repository.KEY_NORMAL -> R.string.preset_normal
            Repository.KEY_MUSIC -> R.string.preset_music
            Repository.KEY_VIDEO -> R.string.preset_video
            Repository.KEY_CALL -> R.string.preset_call
            Repository.KEY_NIGHT -> R.string.preset_night
            else -> R.string.preset_none
        })
    }

    fun output(c: Context, t: OutputType): String = c.getString(when (t) {
        OutputType.SPEAKER -> R.string.out_speaker
        OutputType.WIRED -> R.string.out_wired
        OutputType.BLUETOOTH -> R.string.out_bluetooth
        OutputType.USB -> R.string.out_usb
    })

    fun balance(c: Context, b: BalanceMode): String = c.getString(when (b) {
        BalanceMode.NATURAL -> R.string.balance_natural
        BalanceMode.BALANCED -> R.string.balance_balanced
        BalanceMode.STRONG -> R.string.balance_strong
    })

    fun method(c: Context, m: ActiveMethod): String = c.getString(when (m) {
        ActiveMethod.OFF -> R.string.method_off
        ActiveMethod.GLOBAL -> R.string.method_global
        ActiveMethod.PER_APP -> R.string.method_per_app
        ActiveMethod.PER_APP_WAITING -> R.string.method_waiting
        ActiveMethod.CAPTURE -> R.string.method_capture
        ActiveMethod.PLAYER_ONLY -> R.string.method_player_only
        ActiveMethod.FAILED -> R.string.method_failed
    })
}
