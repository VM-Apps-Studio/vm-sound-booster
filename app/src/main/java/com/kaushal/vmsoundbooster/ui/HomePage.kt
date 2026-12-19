package com.kaushal.vmsoundbooster.ui

import android.content.Intent
import android.view.Gravity
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.ActiveMethod
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.util.Lang
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Home: Boost ON/OFF, slider with +/-, balance, voice boost, honest status, preset, output device, timer, Reset. */
class HomePage(private val a: MainActivity) : MainActivity.Page {
    override val view: View
    private var warningOpen = false

    init {
        val c = a
        val col = c.column(16, 8)
        view = col

        // ---- status card ----
        val (statusCard, sc) = c.card()
        val topRow = c.row()
        val big = c.headline(c.getString(R.string.boost_switch))
        topRow.addView(big, lp(0, WRAP, weight = 1f))
        val sw = c.switchRow("", false) { on ->
            if (on) a.requestNotifications { BoostController.setEnabled(true) } else BoostController.setEnabled(false)
        }.apply { contentDescription = c.getString(R.string.cd_boost_switch) }
        topRow.addView(sw)
        sc.addView(topRow)
        val stateWord = c.statusChip("", null)
        sc.addView(stateWord, lp(WRAP, WRAP, top = c.dp(4)))
        val statusLine = c.text("")
        sc.addView(statusLine, lp(top = c.dp(8)))
        val applied = c.caption("")
        sc.addView(applied, lp(top = c.dp(4)))
        val outputLine = c.caption("")
        sc.addView(outputLine, lp(top = c.dp(4)))
        val hintLine = c.caption("")
        sc.addView(hintLine, lp(top = c.dp(4)))
        val diagBtn = c.button(c.getString(R.string.btn_open_diagnostics), BtnStyle.TEXT) { a.startActivity(Intent(a, DiagnosticsActivity::class.java)) }
        sc.addView(diagBtn, lp(WRAP, WRAP))
        val compatBtn = c.button(c.getString(R.string.btn_allow_compat), BtnStyle.TONAL) { a.startCompatFlow() }
        sc.addView(compatBtn, lp(top = c.dp(4)))
        col.addView(statusCard)

        // ---- boost card ----
        val (boostCard, bc) = c.card()
        val value = c.title("")
        bc.addView(value)
        val sliderRow = c.row()
        val minus = c.iconButton(R.drawable.ic_remove, c.getString(R.string.cd_boost_down), debounce = false) { tryBoost(BoostController.current.boostPercent - BoostMath.STEP) }
        val s0 = BoostController.current
        val slider = c.slider(0f, s0.safetyLimit.toFloat(), 1f, s0.boostPercent.toFloat(), c.getString(R.string.cd_boost_slider))
        slider.setLabelFormatter { c.getString(R.string.percent_fmt, it.toInt()) }
        slider.addOnChangeListener { sl, v, fromUser ->
            if (fromUser) {
                val r = BoostController.requestBoost(v.toInt(), persist = false)
                if (r == BoostController.SetResult.NEEDS_HIGH_WARNING) {
                    sl.value = BoostMath.HIGH_MARK_PERCENT.toFloat().coerceAtMost(sl.valueTo)
                    BoostController.requestBoost(BoostMath.HIGH_MARK_PERCENT, persist = false)
                    showHighWarning(v.toInt())
                }
            }
        }
        slider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            override fun onStopTrackingTouch(slider: Slider) {
                BoostController.commitSettings()
            }
        })
        val plus = c.iconButton(R.drawable.ic_add, c.getString(R.string.cd_boost_up), debounce = false) { tryBoost(BoostController.current.boostPercent + BoostMath.STEP) }
        sliderRow.addView(minus)
        sliderRow.addView(slider, lp(0, WRAP, weight = 1f))
        sliderRow.addView(plus)
        bc.addView(sliderRow)
        val marker = c.caption(c.getString(R.string.high_marker_note, BoostMath.HIGH_MARK_PERCENT))
        bc.addView(marker)
        col.addView(boostCard)

        // ---- balance card ----
        val (balCard, blc) = c.card()
        blc.addView(c.title(c.getString(R.string.balance_title)))
        val modes = BalanceMode.entries
        val group = c.toggleGroup(modes.map { Lang.balance(c, it) }, modes.indexOf(BalanceMode.parse(s0.balance))) { i ->
            BoostController.setBalance(modes[i])
        }
        blc.addView(group, lp(top = c.dp(8)))
        val balExplain = c.caption("")
        blc.addView(balExplain, lp(top = c.dp(8)))
        val voice = c.switchRow(c.getString(R.string.voice_boost), s0.voiceBoost) { BoostController.setVoice(it) }
        blc.addView(voice, lp(top = c.dp(8)))
        blc.addView(c.caption(c.getString(R.string.voice_boost_explain)))
        col.addView(balCard)

        // ---- preset + timer card ----
        val (ptCard, ptc) = c.card()
        val presetLine = c.text("")
        ptc.addView(presetLine)
        val timerLine = c.caption("")
        ptc.addView(timerLine, lp(top = c.dp(4)))
        val quickRow = c.row()
        val changePresetBtn = c.button(c.getString(R.string.btn_change_preset), BtnStyle.OUTLINED) { a.selectTab(MainActivity.TAB_PRESETS) }
        val timerOpen = c.button(c.getString(R.string.btn_timer), BtnStyle.OUTLINED) { a.startActivity(Intent(a, TimerActivity::class.java)) }
        quickRow.addView(changePresetBtn, lp(0, WRAP, weight = 1f).apply { marginEnd = c.dp(8) })
        quickRow.addView(timerOpen, lp(0, WRAP, weight = 1f))
        ptc.addView(quickRow, lp(top = c.dp(10)))
        val timerCancel = c.button(c.getString(R.string.btn_cancel_timer), BtnStyle.TEXT) { BoostController.cancelTimer() }
        ptc.addView(timerCancel, lp(WRAP, WRAP, top = c.dp(2)))
        col.addView(ptCard)

        // ---- reset + safety ----
        val reset = c.button(c.getString(R.string.btn_reset_normal), BtnStyle.FILLED, R.drawable.ic_restart) { BoostController.resetToNormal() }
        col.addView(reset, lp(bottom = c.dp(8)))
        col.addView(c.caption(c.getString(R.string.hearing_note)).apply { gravity = Gravity.CENTER }, lp(bottom = c.dp(24)))

        // ---- bind state ----
        val state = combine(BoostController.settings, AudioEngine.status, BoostController.activePreset, BoostController.output, BoostController.timerEnd) { s, st, p, o, t ->
            arrayOf(s, st, p, o, t)
        }
        with(a) {
            state.collectOnStart {
                val s = BoostController.current
                val st = AudioEngine.status.value
                sw.setSilently(s.enabled)
                if (slider.valueTo != s.safetyLimit.toFloat()) slider.valueTo = s.safetyLimit.toFloat()
                if (slider.value.toInt() != s.boostPercent && !slider.isPressed) slider.value = s.boostPercent.coerceIn(0, s.safetyLimit).toFloat()
                value.text = c.getString(R.string.boost_value_of_fmt, s.boostPercent, s.safetyLimit)
                group.selectIndex(modes.indexOf(BalanceMode.parse(s.balance)))
                balExplain.text = c.getString(when (BalanceMode.parse(s.balance)) {
                    BalanceMode.NATURAL -> R.string.balance_natural_explain
                    BalanceMode.BALANCED -> R.string.balance_balanced_explain
                    BalanceMode.STRONG -> R.string.balance_strong_explain
                })
                voice.setSilently(s.voiceBoost)

                val working = s.enabled && (st.appliedPercent > 0 || (s.boostPercent == 0 && st.method != ActiveMethod.PER_APP_WAITING))
                stateWord.text = c.getString(when {
                    !s.enabled -> R.string.state_off
                    working -> R.string.state_on
                    else -> R.string.state_on_not_applied
                })
                stateWord.background?.setTint(c.color(when {
                    !s.enabled -> com.google.android.material.R.attr.colorSurfaceVariant
                    working -> com.google.android.material.R.attr.colorPrimaryContainer
                    else -> com.google.android.material.R.attr.colorErrorContainer
                }))
                statusLine.text = Lang.method(c, st.method)
                applied.text = c.getString(R.string.applied_now_fmt, st.appliedPercent)
                outputLine.text = c.getString(R.string.output_now_fmt, Lang.output(c, BoostController.output.value))
                val showCompat = s.enabled && s.compatMode && !st.captureRunning && BoostController.projectionData == null && android.os.Build.VERSION.SDK_INT >= 29
                compatBtn.gone(!showCompat)
                hintLine.text = when {
                    st.method == ActiveMethod.PER_APP_WAITING -> c.getString(R.string.hint_waiting)
                    st.method == ActiveMethod.GLOBAL -> c.getString(R.string.hint_global)
                    BoostController.inCall && s.enabled -> c.getString(R.string.hint_in_call)
                    else -> ""
                }
                hintLine.gone(hintLine.text.isEmpty())
                diagBtn.gone(!s.enabled)
                val p = BoostController.activePreset.value
                val modified = p != null && (p.boostPercent != s.boostPercent || p.balance != s.balance || p.voiceBoost != s.voiceBoost ||
                    p.bassStrength != s.bassStrength || BoostMath.decodeLevels(p.eqLevels) != BoostMath.decodeLevels(s.eqLevels))
                presetLine.text = c.getString(if (modified) R.string.active_preset_changed_fmt else R.string.active_preset_fmt, Lang.presetName(c, p))
                timerCancel.gone(BoostController.timerEnd.value == 0L)
                updateTimer(timerLine)
            }
        }
        a.lifecycleScope.launch {
            a.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) { updateTimer(timerLine); delay(1000) }
            }
        }
    }

    private fun updateTimer(t: android.widget.TextView) {
        val ms = BoostController.timerRemainingMs()
        t.text = if (ms > 0) a.getString(R.string.timer_left_fmt, BoostMath.formatRemaining(ms)) else a.getString(R.string.timer_none)
    }

    private fun tryBoost(p: Int) {
        val r = BoostController.requestBoost(p)
        if (r == BoostController.SetResult.NEEDS_HIGH_WARNING) showHighWarning(p)
    }

    private fun showHighWarning(target: Int) {
        if (warningOpen) return
        warningOpen = true
        MaterialAlertDialogBuilder(a)
            .setTitle(R.string.high_warning_title)
            .setMessage(a.getString(R.string.high_warning_msg, BoostMath.HIGH_MARK_PERCENT))
            .setPositiveButton(R.string.high_warning_yes) { _, _ -> BoostController.acceptHighWarning(target) }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener { warningOpen = false }
            .show()
    }
}
