package com.kaushal.vmsoundbooster.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.kaushal.vmsoundbooster.App
import com.kaushal.vmsoundbooster.BuildConfig
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.data.BackupCodec
import com.kaushal.vmsoundbooster.data.BackupData
import com.kaushal.vmsoundbooster.data.BackupException
import com.kaushal.vmsoundbooster.util.AppUpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : BaseActivity() {

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { export(it) } }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { import(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = setScreen(getString(R.string.screen_settings))
        val s = BoostController.current
        val repo = BoostController.repo

        // Language
        val (lc, li) = card()
        li.addView(title(getString(R.string.set_language)))
        li.addView(toggleGroup(listOf("हिन्दी", "English"), if (s.language == "en") 1 else 0) { i ->
            val lang = if (i == 1) "en" else "hi"
            lifecycleScope.launch {
                repo.settings.update { it.copy(language = lang) }
                com.kaushal.vmsoundbooster.service.Notifier.ensureChannels(this@SettingsActivity)
                com.kaushal.vmsoundbooster.service.SurfaceUpdater.refreshAll(applicationContext)
                // Update in place with ZERO horizontal slide and preserved scroll position.
                recreateSilently()
            }
        }, lp(top = dp(8)))
        col.addView(lc)

        // Theme (UI Engine v2.0: Mode + 6+1 Dynamic Dual-Tone Swatches + AMOLED + Live Preview)
        val (tc, ti) = card()
        ti.addView(title(getString(R.string.set_theme)))
        val themes = listOf("dark", "light", "system")
        ti.addView(toggleGroup(listOf(getString(R.string.theme_dark), getString(R.string.theme_light), getString(R.string.theme_system)), themes.indexOf(s.theme).coerceAtLeast(0)) { i ->
            lifecycleScope.launch { repo.settings.update { it.copy(theme = themes[i]) }; App.applyTheme(themes[i]); recreateSilently() }
        }, lp(top = dp(8)))

        ti.addView(caption(getString(R.string.set_accent_scheme)), lp(top = dp(12)))
        val swatchRow = row().apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        ThemeEngine.SCHEMES.forEach { scheme ->
            val selected = s.accentScheme == scheme.key
            val swatch = object : android.view.View(this@SettingsActivity) {
                private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                override fun onDraw(canvas: android.graphics.Canvas) {
                    val cx = width / 2f
                    val cy = height / 2f
                    val r = (minOf(width, height) / 2f) - dp(4).toFloat()
                    paint.style = android.graphics.Paint.Style.FILL
                    paint.color = scheme.primaryPreview
                    val rect = android.graphics.RectF(cx - r, cy - r, cx + r, cy + r)
                    canvas.drawArc(rect, 90f, 180f, true, paint)
                    paint.color = scheme.containerPreview
                    canvas.drawArc(rect, -90f, 180f, true, paint)
                    if (selected) {
                        paint.style = android.graphics.Paint.Style.STROKE
                        paint.strokeWidth = dp(2).toFloat()
                        paint.color = color(com.google.android.material.R.attr.colorOnSurface)
                        canvas.drawCircle(cx, cy, r + dp(2).toFloat(), paint)
                    }
                }
            }.apply {
                contentDescription = getString(scheme.labelRes)
                setOnClickListener {
                    if (BoostController.current.accentScheme != scheme.key) {
                        lifecycleScope.launch {
                            repo.settings.update { it.copy(accentScheme = scheme.key) }
                            recreateSilently()
                        }
                    }
                }
            }
            swatchRow.addView(swatch, android.widget.LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        ti.addView(swatchRow, lp(top = dp(6)))

        val amoledRow = switchRow(getString(R.string.set_amoled), s.amoled) { on ->
            lifecycleScope.launch {
                repo.settings.update { it.copy(amoled = on) }
                recreateSilently()
            }
        }
        ti.addView(amoledRow, lp(top = dp(8)))

        // Compact Live Preview strip
        val previewBox = android.widget.LinearLayout(this@SettingsActivity).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(color(com.google.android.material.R.attr.colorSurfaceVariant))
            }
        }
        previewBox.addView(caption(getString(R.string.set_theme_preview)).apply {
            setTextColor(color(com.google.android.material.R.attr.colorOnSurface))
        }, lp(0, WRAP, weight = 1f))
        previewBox.addView(android.widget.TextView(this@SettingsActivity).apply {
            text = "80%"
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(color(com.google.android.material.R.attr.colorOnPrimary))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(color(com.google.android.material.R.attr.colorPrimary))
            }
        }, lp(WRAP, WRAP).apply { marginEnd = dp(8) })
        previewBox.addView(VmSwitch(this@SettingsActivity, true).apply { isClickable = false }, lp(WRAP, WRAP))
        ti.addView(previewBox, lp(top = dp(10)))
        col.addView(tc)

        // Safety
        val (sc, si) = card()
        si.addView(title(getString(R.string.set_safety)))
        val limitText = text("")
        si.addView(limitText, lp(top = dp(4)))
        si.addView(caption(getString(R.string.hearing_note)), lp(top = dp(4)))
        si.addView(button(getString(R.string.set_safety_change), BtnStyle.OUTLINED) { changeLimit() }, lp(top = dp(8)))
        col.addView(sc)

        // Behaviour
        val (bc, bi) = card()
        bi.addView(title(getString(R.string.set_behaviour)))
        val restore = switchRow(getString(R.string.set_restore), s.restoreOnBoot) { v -> lifecycleScope.launch { repo.settings.update { it.copy(restoreOnBoot = v) } } }
        bi.addView(restore)
        bi.addView(caption(getString(R.string.set_restore_explain)))
        bi.addView(button(getString(R.string.btn_battery), BtnStyle.TEXT) { openBatterySettings() }, lp(WRAP, WRAP))
        var compatRef: VmSwitchRow? = null
        val compat = switchRow(getString(R.string.set_compat), s.compatMode) { on ->
            if (on) { compatRef?.setSilently(false); startCompatFlow() } else turnCompatOff()
        }
        compatRef = compat
        bi.addView(compat, lp(top = dp(8)))
        bi.addView(caption(getString(R.string.set_compat_explain)))
        val simpleGain = switchRow(getString(R.string.set_simple_gain), s.simpleGainMode) { BoostController.setSimpleGainMode(it) }
        bi.addView(simpleGain, lp(top = dp(8)))
        bi.addView(caption(getString(R.string.set_simple_gain_explain)))
        col.addView(bc)

        // Permissions help
        val (pc, pi) = card()
        pi.addView(title(getString(R.string.set_permissions)))
        pi.addView(text(getString(R.string.set_permissions_list)), lp(top = dp(4)))
        val pr = row()
        pr.addView(button(getString(R.string.btn_allow_notifications), BtnStyle.OUTLINED) { requestNotifications { if (!it) openNotificationSettings() } }, lp(0, WRAP, weight = 1f).apply { marginEnd = dp(8) })
        pr.addView(button(getString(R.string.btn_overlay_short), BtnStyle.OUTLINED) { openOverlaySettings() }, lp(0, WRAP, weight = 1f))
        pi.addView(pr, lp(top = dp(8)))
        pi.addView(button(getString(R.string.btn_battery), BtnStyle.OUTLINED) { openBatterySettings() }, lp(top = dp(8)))
        pi.addView(button(getString(R.string.btn_app_settings), BtnStyle.TEXT) { openAppSettings() }, lp(WRAP, WRAP))
        col.addView(pc)

        // Backup
        val (kc, ki) = card()
        ki.addView(title(getString(R.string.set_backup)))
        ki.addView(caption(getString(R.string.set_backup_explain)), lp(top = dp(4)))
        val kr = row()
        kr.addView(button(getString(R.string.btn_backup), BtnStyle.TONAL) { exportLauncher.launch("vm-sound-booster-backup.json") }, lp(0, WRAP, weight = 1f).apply { marginEnd = dp(8) })
        kr.addView(button(getString(R.string.btn_restore), BtnStyle.OUTLINED) { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, lp(0, WRAP, weight = 1f))
        ki.addView(kr, lp(top = dp(8)))
        col.addView(kc)

        // Tools
        val (oc, oi) = card()
        oi.addView(button(getString(R.string.screen_diagnostics), BtnStyle.OUTLINED) { startActivity(Intent(this, DiagnosticsActivity::class.java)) })
        oi.addView(button(getString(R.string.screen_setup), BtnStyle.OUTLINED) { startActivity(Intent(this, SetupActivity::class.java)) }, lp(top = dp(8)))
        oi.addView(button(getString(R.string.btn_check_updates), BtnStyle.OUTLINED) { AppUpdateChecker.checkAndPrompt(this) }, lp(top = dp(8)))
        col.addView(oc)

        // Privacy + about + app files
        val (ac, ai) = card()
        ai.addView(title(getString(R.string.set_privacy)))
        ai.addView(text(getString(R.string.privacy_text)), lp(top = dp(4)))
        ai.addView(title(getString(R.string.set_about)), lp(top = dp(12)))
        ai.addView(text(getString(R.string.about_fmt, BuildConfig.VERSION_NAME)), lp(top = dp(4)))
        ai.addView(title(getString(R.string.set_app_files)), lp(top = dp(12)))
        ai.addView(text(getString(R.string.app_files_text)), lp(top = dp(4)))
        col.addView(ac)

        // Erase
        val (ec, ei) = card()
        ei.addView(title(getString(R.string.set_erase)))
        ei.addView(caption(getString(R.string.set_erase_explain)), lp(top = dp(4)))
        ei.addView(button(getString(R.string.btn_erase), BtnStyle.FILLED, R.drawable.ic_delete) { erase() }.apply {
            backgroundTintList = android.content.res.ColorStateList.valueOf(color(com.google.android.material.R.attr.colorError))
            setTextColor(color(com.google.android.material.R.attr.colorOnError))
            iconTint = android.content.res.ColorStateList.valueOf(color(com.google.android.material.R.attr.colorOnError))
        }, lp(top = dp(8), bottom = dp(24)))
        col.addView(ec)

        BoostController.settings.collectOnStart { st ->
            limitText.text = getString(R.string.set_safety_now_fmt, st.safetyLimit, BoostMath.HIGH_MARK_PERCENT)
            restore.setSilently(st.restoreOnBoot)
            compat.setSilently(st.compatMode)
            simpleGain.setSilently(st.simpleGainMode)
        }
    }

    /** Raising the limit needs an explicit confirmation screen; lowering is immediate. */
    private fun changeLimit() {
        val cur = BoostController.current.safetyLimit
        val labels = BoostMath.SAFETY_LIMITS.map { getString(R.string.percent_fmt, it) }.toTypedArray()
        MaterialAlertDialogBuilder(this).setTitle(R.string.set_safety)
            .setSingleChoiceItems(labels, BoostMath.SAFETY_LIMITS.indexOf(cur)) { d, i ->
                d.dismiss()
                val v = BoostMath.SAFETY_LIMITS[i]
                if (v > cur) {
                    MaterialAlertDialogBuilder(this).setTitle(R.string.raise_limit_title)
                        .setMessage(getString(R.string.raise_limit_msg, v))
                        .setPositiveButton(R.string.raise_limit_yes) { _, _ -> setLimit(v) }
                        .setNegativeButton(R.string.cancel, null).show()
                } else setLimit(v)
            }.setNegativeButton(R.string.cancel, null).show()
    }

    private fun setLimit(v: Int) {
        BoostController.setSafetyLimit(v)
    }

    private fun export(uri: Uri) = lifecycleScope.launch {
        val ok = try {
            val json = BoostController.repo.exportJson()
            withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray(Charsets.UTF_8)) } }
            true
        } catch (t: Throwable) { false }
        info(getString(R.string.set_backup), getString(if (ok) R.string.backup_done else R.string.backup_failed))
    }

    private fun import(uri: Uri) = lifecycleScope.launch {
        val data: BackupData = try {
            val text = withContext(Dispatchers.IO) {
                contentResolver.openInputStream(uri)!!.use { s -> val b = s.readBytes(); require(b.size < 2_000_000); String(b, Charsets.UTF_8) }
            }
            BackupCodec.decode(text, BoostController.current)
        } catch (e: BackupException) {
            info(getString(R.string.btn_restore), getString(R.string.restore_invalid_fmt, reason(e.reason))); return@launch
        } catch (t: Throwable) {
            info(getString(R.string.btn_restore), getString(R.string.restore_invalid_fmt, getString(R.string.restore_reason_read))); return@launch
        }
        val msg = getString(R.string.restore_confirm_fmt, data.presets.size, data.profiles.size, data.exportedAt.ifBlank { "-" })
        confirm(getString(R.string.btn_restore), msg, getString(R.string.restore_replace), destructive = true) {
            lifecycleScope.launch {
                BoostController.repo.restore(data)
                BoostController.onRestored()
                App.applyTheme(BoostController.current.theme)
                info(getString(R.string.btn_restore), getString(R.string.restore_done_fmt, data.presets.size, data.profiles.size))
            }
        }
    }

    private fun reason(r: BackupException.Reason) = getString(when (r) {
        BackupException.Reason.NOT_JSON -> R.string.restore_reason_json
        BackupException.Reason.WRONG_APP -> R.string.restore_reason_app
        BackupException.Reason.NEWER_VERSION -> R.string.restore_reason_version
        BackupException.Reason.BAD_PRESET -> R.string.restore_reason_preset
        BackupException.Reason.BAD_PROFILE -> R.string.restore_reason_profile
        BackupException.Reason.NO_PRESETS -> R.string.restore_reason_empty
    })

    /** Strong confirmation: the user must type the confirm word. */
    private fun erase() {
        val word = getString(R.string.erase_word)
        val til = TextInputLayout(this).apply {
            hint = getString(R.string.erase_type_fmt, word)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
            boxBackgroundColor = color(com.google.android.material.R.attr.colorSurfaceVariant)
            boxStrokeWidth = 0
            boxStrokeWidthFocused = 0
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        val et = TextInputEditText(til.context).apply { setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT }
        til.addView(et)
        val d = MaterialAlertDialogBuilder(this).setTitle(R.string.erase_title).setMessage(R.string.erase_msg).setView(til)
            .setPositiveButton(R.string.btn_erase, null).setNegativeButton(R.string.cancel, null).create()
        d.setOnShowListener {
            d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).onClickOnce {
                if (et.text?.toString()?.trim()?.equals(word, ignoreCase = true) != true) { til.error = getString(R.string.erase_wrong); return@onClickOnce }
                d.dismiss()
                BoostController.eraseAll {
                    App.applyTheme("dark")
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
                    finish()
                }
            }
        }
        d.show()
    }

    @Suppress("unused") private val sdk = Build.VERSION.SDK_INT
}
