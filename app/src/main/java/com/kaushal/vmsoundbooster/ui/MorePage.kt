package com.kaushal.vmsoundbooster.ui

import android.content.Intent
import android.view.View
import android.widget.ImageView
import com.kaushal.vmsoundbooster.R

/** Every other screen, one tap away. */
class MorePage(private val a: MainActivity) : MainActivity.Page {
    override val view: View

    init {
        val c = a
        val col = c.column(16, 8)
        view = col
        val entries = listOf(
            Triple(R.string.screen_player, R.string.screen_player_sub, PlayerActivity::class.java) to R.drawable.ic_play,
            Triple(R.string.screen_timer, R.string.screen_timer_sub, TimerActivity::class.java) to R.drawable.ic_timer,
            Triple(R.string.screen_profiles, R.string.screen_profiles_sub, ProfilesActivity::class.java) to R.drawable.ic_headphones,
            Triple(R.string.screen_floating, R.string.screen_floating_sub, FloatingActivity::class.java) to R.drawable.ic_bubble,
            Triple(R.string.screen_diagnostics, R.string.screen_diagnostics_sub, DiagnosticsActivity::class.java) to R.drawable.ic_diag,
            Triple(R.string.screen_settings, R.string.screen_settings_sub, SettingsActivity::class.java) to R.drawable.ic_settings,
            Triple(R.string.screen_setup, R.string.screen_setup_sub, SetupActivity::class.java) to R.drawable.ic_help
        )
        entries.forEach { (t, icon) ->
            val (title, sub, cls) = t
            val (card, inner) = c.card()
            val r = c.row()
            r.addView(ImageView(c).apply {
                setImageResource(icon)
                setColorFilter(c.color(com.google.android.material.R.attr.colorPrimary))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, lp(c.dp(24), c.dp(24)))
            val texts = c.column(16, 0)
            texts.addView(c.title(c.getString(title)))
            texts.addView(c.caption(c.getString(sub)))
            r.addView(texts, lp(0, WRAP, weight = 1f))
            inner.addView(r)
            card.minimumHeight = c.dp(56)
            card.isClickable = true; card.isFocusable = true
            card.contentDescription = c.getString(title) + ". " + c.getString(sub)
            card.onClickOnce { a.startActivity(Intent(a, cls)) }
            col.addView(card)
        }
    }
}
