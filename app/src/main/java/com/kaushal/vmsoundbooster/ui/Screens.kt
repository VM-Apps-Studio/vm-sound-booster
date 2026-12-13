package com.kaushal.vmsoundbooster.ui

import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.ActiveMethod
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.audio.DiagResult
import com.kaushal.vmsoundbooster.audio.Diagnostics
import com.kaushal.vmsoundbooster.audio.OutputType
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.data.DeviceProfileEntity
import com.kaushal.vmsoundbooster.data.PresetEntity
import com.kaushal.vmsoundbooster.service.Notifier
import com.kaushal.vmsoundbooster.util.Lang
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

// ============================== Timer ==============================

class TimerActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = setScreen(getString(R.string.screen_timer))
        val (card, inner) = card()
        val left = headline("")
        inner.addView(left)
        val note = caption(getString(R.string.timer_explain))
        inner.addView(note, lp(top = dp(8)))
        val offNote = text(getString(R.string.timer_needs_on))
        inner.addView(offNote, lp(top = dp(8)))
        val turnOn = button(getString(R.string.btn_turn_on), BtnStyle.TONAL) { requestNotifications { BoostController.setEnabled(true) } }
        inner.addView(turnOn, lp(top = dp(8)))
        col.addView(card)

        val (choices, ci) = card()
        ci.addView(title(getString(R.string.timer_start)))
        val grid = column()
        BoostMath.TIMER_CHOICES_MIN.chunked(2).forEach { pair ->
            val r = row()
            pair.forEach { m ->
                r.addView(button(getString(R.string.minutes_fmt, m), BtnStyle.OUTLINED) { start(m) }, lp(0, WRAP, weight = 1f).apply { marginEnd = dp(8) })
            }
            grid.addView(r)
        }
        ci.addView(grid, lp(top = dp(8)))
        ci.addView(button(getString(R.string.timer_custom), BtnStyle.TONAL) {
            inputDialog(getString(R.string.timer_custom), getString(R.string.timer_custom_hint), "", number = true,
                validate = { s -> if (BoostMath.validCustomMinutes(s.trim().toIntOrNull())) null else getString(R.string.err_minutes) },
                onOk = { start(it.toInt()) }, scope = lifecycleScope)
        }, lp(top = dp(8)))
        col.addView(choices)

        val (running, ri) = card()
        val r = row()
        val extend = button(getString(R.string.timer_extend_fmt, 15), BtnStyle.OUTLINED) { BoostController.extendTimer(15) }
        val cancel = button(getString(R.string.btn_cancel_timer), BtnStyle.TEXT) { BoostController.cancelTimer() }
        r.addView(extend, lp(0, WRAP, weight = 1f)); r.addView(cancel, lp(0, WRAP, weight = 1f))
        ri.addView(r)
        col.addView(running)

        combine(BoostController.settings, BoostController.timerEnd) { s, t -> s to t }.collectOnStart { (s, t) ->
            offNote.gone(s.enabled); turnOn.gone(s.enabled)
            grid.isEnabled = s.enabled
            for (i in 0 until grid.childCount) (grid.getChildAt(i) as LinearLayout).let { rr -> for (j in 0 until rr.childCount) rr.getChildAt(j).isEnabled = s.enabled }
            running.gone(t == 0L)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val ms = BoostController.timerRemainingMs()
                    left.text = if (ms > 0) getString(R.string.timer_left_fmt, BoostMath.formatRemaining(ms)) else getString(R.string.timer_none)
                    delay(1000)
                }
            }
        }
    }

    private fun start(m: Int) {
        if (!BoostController.current.enabled) { info(getString(R.string.screen_timer), getString(R.string.timer_needs_on)); return }
        BoostController.startTimer(m)
    }
}

// ============================== Auto profiles ==============================

class ProfilesActivity : BaseActivity() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = setScreen(getString(R.string.screen_profiles))
        col.addView(caption(getString(R.string.profiles_intro)), lp(bottom = dp(8)))
        col.addView(switchRow(getString(R.string.profiles_notify), BoostController.current.notifyProfileChange) { v ->
            lifecycleScope.launch { BoostController.repo.settings.update { it.copy(notifyProfileChange = v) } }
        })
        list = column()
        col.addView(list, lp(top = dp(8)))
        list.addView(progress())
        col.addView(caption(getString(R.string.profiles_bt_note)), lp(top = dp(8), bottom = dp(24)))
        val repo = BoostController.repo
        combine(repo.profiles, repo.presets, BoostController.output) { a, b, c -> Triple(a, b, c) }.collectOnStart { (profiles, presets, out) ->
            render(profiles, presets, out)
        }
    }

    private fun render(profiles: List<DeviceProfileEntity>, presets: List<PresetEntity>, out: OutputType) {
        list.removeAllViews()
        OutputType.entries.forEach { type ->
            val p = profiles.firstOrNull { it.outputType == type.name } ?: DeviceProfileEntity(type.name, false, null, null)
            val (card, inner) = card()
            val top = row()
            top.addView(title(Lang.output(this, type)), lp(0, WRAP, weight = 1f))
            if (type == out) top.addView(statusChip(getString(R.string.label_connected), true))
            inner.addView(top)
            inner.addView(switchRow(getString(R.string.profile_use), p.enabled) { v -> save(p.copy(enabled = v)) })
            val what = when {
                p.presetId != null -> getString(R.string.profile_uses_preset_fmt, Lang.presetName(this, presets.firstOrNull { it.id == p.presetId }))
                p.boostPercent != null -> getString(R.string.profile_uses_boost_fmt, p.boostPercent)
                else -> getString(R.string.profile_nothing)
            }
            inner.addView(caption(what))
            val r = row()
            r.addView(button(getString(R.string.profile_pick_preset), BtnStyle.OUTLINED) { pickPreset(p, presets) }, lp(0, WRAP, weight = 1f).apply { marginEnd = dp(8) })
            r.addView(button(getString(R.string.profile_pick_boost), BtnStyle.OUTLINED) { pickBoost(p) }, lp(0, WRAP, weight = 1f))
            inner.addView(r, lp(top = dp(8)))
            list.addView(card)
        }
    }

    private fun save(p: DeviceProfileEntity) = lifecycleScope.launch { BoostController.repo.saveProfile(p) }

    private fun pickPreset(p: DeviceProfileEntity, presets: List<PresetEntity>) {
        if (presets.isEmpty()) { info(getString(R.string.screen_profiles), getString(R.string.presets_empty)); return }
        val names = presets.map { Lang.presetName(this, it) }.toTypedArray()
        val sel = presets.indexOfFirst { it.id == p.presetId }
        MaterialAlertDialogBuilder(this).setTitle(R.string.profile_pick_preset)
            .setSingleChoiceItems(names, sel) { d, i -> save(p.copy(presetId = presets[i].id, boostPercent = null, enabled = true)); d.dismiss() }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun pickBoost(p: DeviceProfileEntity) {
        val s = BoostController.current
        val max = if (s.highAccepted) s.safetyLimit else minOf(s.safetyLimit, BoostMath.HIGH_MARK_PERCENT)
        val col = column(24, 8)
        val start = (p.boostPercent ?: s.boostPercent).coerceIn(0, max)
        val label = text(getString(R.string.boost_value_fmt, start))
        val sl = slider(0f, max.toFloat(), 1f, start.toFloat(), getString(R.string.cd_boost_slider))
        sl.addOnChangeListener { _, v, _ -> label.text = getString(R.string.boost_value_fmt, v.toInt()) }
        col.addView(label); col.addView(sl)
        MaterialAlertDialogBuilder(this).setTitle(R.string.profile_pick_boost).setView(col)
            .setPositiveButton(R.string.save) { _, _ -> save(p.copy(presetId = null, boostPercent = sl.value.toInt(), enabled = true)) }
            .setNegativeButton(R.string.cancel, null).show()
    }
}

// ============================== Floating button + notification ==============================

class FloatingActivity : BaseActivity() {
    private lateinit var permState: android.widget.TextView
    private lateinit var permBtn: View
    private lateinit var notifState: android.widget.TextView
    private lateinit var notifBtn: View
    private lateinit var floatSwitch: com.google.android.material.materialswitch.MaterialSwitch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = setScreen(getString(R.string.screen_floating))
        val (fc, fi) = card()
        fi.addView(title(getString(R.string.floating_title)))
        fi.addView(caption(getString(R.string.floating_explain)), lp(top = dp(4)))
        floatSwitch = switchRow(getString(R.string.floating_switch), BoostController.current.floatingEnabled) { on ->
            if (on && !canOverlay()) {
                floatSwitch.setSilently(false)
                confirm(getString(R.string.floating_title), getString(R.string.overlay_explain), getString(R.string.btn_open_permission)) { openOverlaySettings() }
            } else BoostController.setFloating(on)
        }
        fi.addView(floatSwitch, lp(top = dp(8)))
        permState = text("")
        fi.addView(permState, lp(top = dp(4)))
        permBtn = button(getString(R.string.btn_open_permission), BtnStyle.TONAL) { openOverlaySettings() }
        fi.addView(permBtn, lp(top = dp(4)))
        fi.addView(button(getString(R.string.floating_reset_pos), BtnStyle.TEXT) {
            val on = BoostController.current.floatingEnabled
            BoostController.saveBubblePosition(-1, 300)
            if (on) { BoostController.setFloating(false); BoostController.setFloating(true) }
        }, lp(WRAP, WRAP))
        col.addView(fc)

        val (nc, ni) = card()
        ni.addView(title(getString(R.string.notif_title)))
        ni.addView(caption(getString(R.string.notif_explain)), lp(top = dp(4)))
        notifState = text("")
        ni.addView(notifState, lp(top = dp(8)))
        notifBtn = button(getString(R.string.btn_allow_notifications), BtnStyle.TONAL) {
            requestNotifications { ok -> if (!ok) openNotificationSettings(); refreshState() }
        }
        ni.addView(notifBtn, lp(top = dp(4)))
        col.addView(nc)

        val (wc, wi) = card()
        wi.addView(title(getString(R.string.widget_title)))
        wi.addView(text(getString(R.string.widget_howto)), lp(top = dp(4)))
        wi.addView(title(getString(R.string.tile_title)), lp(top = dp(12)))
        wi.addView(text(getString(R.string.tile_howto)), lp(top = dp(4)))
        col.addView(wc)

        BoostController.settings.collectOnStart { floatSwitch.setSilently(it.floatingEnabled) }
    }

    override fun onResume() { super.onResume(); refreshState() }

    private fun refreshState() {
        val ok = canOverlay()
        permState.text = getString(if (ok) R.string.perm_granted else R.string.perm_missing)
        permBtn.gone(ok)
        val n = Notifier.canPost(this)
        notifState.text = getString(if (n) R.string.perm_granted else R.string.perm_missing)
        notifBtn.gone(n)
    }
}

// ============================== Diagnostics ==============================

class DiagnosticsActivity : BaseActivity() {
    private lateinit var results: LinearLayout
    private lateinit var runBtn: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = setScreen(getString(R.string.screen_diagnostics))
        val (nc, ni) = card()
        val now = title("")
        ni.addView(now)
        ni.addView(caption(getString(R.string.diag_intro)), lp(top = dp(4)))
        runBtn = button(getString(R.string.diag_run), BtnStyle.FILLED, R.drawable.ic_play) { run() }
        ni.addView(runBtn, lp(top = dp(8)))
        col.addView(nc)
        results = column()
        col.addView(results)
        results.addView(caption(getString(R.string.diag_empty)))

        val (vc, vi) = card()
        vi.addView(title(getString(R.string.volume_helper_title)))
        vi.addView(text(getString(R.string.volume_helper_explain)), lp(top = dp(4)))
        vi.addView(button(getString(R.string.volume_helper_btn), BtnStyle.TONAL) {
            Diagnostics.setMediaVolumeMax(this)
        }, lp(top = dp(8)))
        col.addView(vc)
        val compatRow = button(getString(R.string.btn_allow_compat), BtnStyle.OUTLINED) { startCompatFlow() }
        col.addView(compatRow, lp(bottom = dp(24)))
        AudioEngine.status.collectOnStart { st -> now.text = getString(R.string.diag_active_now_fmt, Lang.method(this, st.method)) }
    }

    private fun run() {
        runBtn.isEnabled = false
        results.removeAllViews()
        results.addView(progress())
        results.addView(caption(getString(R.string.diag_running)))
        lifecycleScope.launch {
            val r = try { Diagnostics.run(this@DiagnosticsActivity) } catch (t: Throwable) { null }
            runBtn.isEnabled = true
            results.removeAllViews()
            if (r == null) { results.addView(text(getString(R.string.diag_failed))); return@launch }
            show(r)
        }
    }

    private fun item(name: String, ok: Boolean?, detail: String) {
        val (c, i) = card()
        val r = row()
        r.addView(title(name), lp(0, WRAP, weight = 1f))
        r.addView(statusChip(getString(when (ok) { true -> R.string.diag_ok; false -> R.string.diag_no; null -> R.string.diag_info }), ok))
        i.addView(r)
        i.addView(caption(detail), lp(top = dp(4)))
        results.addView(c)
    }

    private fun show(r: DiagResult) {
        val tone = r.toneChain
        item(getString(R.string.diag_tone), r.tonePlayed && tone?.gainAttached == true,
            if (tone == null) getString(R.string.diag_tone_fail)
            else getString(R.string.diag_tone_detail,
                yesNo(r.tonePlayed), yesNo(tone.dynamics), yesNo(tone.loudness), yesNo(tone.equalizer), yesNo(tone.bassStrengthSupported)))
        val gOk = r.globalAlreadyActive || r.globalTest?.gainAttached == true
        item(getString(R.string.diag_global), gOk,
            if (r.globalAlreadyActive) getString(R.string.diag_global_active)
            else if (gOk) getString(R.string.diag_global_possible) else getString(R.string.diag_global_no, r.globalTest?.error ?: "-"))
        item(getString(R.string.diag_per_app), if (r.perAppSessions > 0) true else null,
            if (r.perAppSessions > 0) getString(R.string.diag_per_app_yes, r.perAppSessions, r.perAppPackages.joinToString(", "))
            else getString(R.string.diag_per_app_none, r.broadcastsSeen, r.activePlaybacks))
        item(getString(R.string.diag_capture), if (!r.captureSupported) false else if (r.captureRunning) true else null,
            when {
                !r.captureSupported -> getString(R.string.diag_capture_old, r.sdk)
                r.captureRunning -> getString(R.string.diag_capture_running)
                else -> getString(R.string.diag_capture_off)
            })
        item(getString(R.string.diag_eq), r.eq.bandCount > 0,
            if (r.eq.bandCount > 0) getString(R.string.diag_eq_detail, r.eq.bandCount, r.eq.presetNames.size) else getString(R.string.eq_unavailable))
        item(getString(R.string.diag_bass), r.eq.bassSupported, getString(if (r.eq.bassSupported) R.string.diag_bass_yes else R.string.not_supported_phone))
        item(getString(R.string.diag_volume), null, getString(R.string.diag_volume_detail, r.mediaVolume, r.mediaMax))
        item(getString(R.string.diag_summary), r.activeMethod != ActiveMethod.PER_APP_WAITING && r.activeMethod != ActiveMethod.FAILED,
            getString(R.string.diag_summary_fmt, Lang.method(this, r.activeMethod), Build.MANUFACTURER, Build.MODEL, r.sdk))
    }

    private fun yesNo(b: Boolean) = getString(if (b) R.string.yes else R.string.no)
}
