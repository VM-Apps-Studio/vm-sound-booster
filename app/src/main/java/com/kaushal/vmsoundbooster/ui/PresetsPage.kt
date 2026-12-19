package com.kaushal.vmsoundbooster.ui

import android.view.View
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.data.PresetEntity
import com.kaushal.vmsoundbooster.data.Repository
import com.kaushal.vmsoundbooster.util.Lang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Presets: list, apply, create from current, edit, rename, duplicate, delete (with confirmation). */
class PresetsPage(private val a: MainActivity) : MainActivity.Page {
    override val view: View
    private val list: LinearLayout
    private val repo = BoostController.repo

    init {
        val c = a
        val col = c.column(16, 8)
        view = col
        col.addView(c.caption(c.getString(R.string.presets_intro)), lp(bottom = c.dp(8)))
        col.addView(c.button(c.getString(R.string.btn_new_preset), BtnStyle.FILLED, R.drawable.ic_add) { newPreset() }, lp(bottom = c.dp(12)))
        list = c.column()
        col.addView(list)
        val loading = c.progress()
        list.addView(loading)
        with(a) {
            combine(repo.presets, BoostController.activePreset) { l, p -> l to p }.collectOnStart { (items, active) -> render(items, active) }
        }
    }

    private fun render(items: List<PresetEntity>, active: PresetEntity?) {
        val c = a
        list.removeAllViews()
        if (items.isEmpty()) {
            val (card, inner) = c.card()
            inner.addView(c.title(c.getString(R.string.presets_empty)))
            inner.addView(c.button(c.getString(R.string.btn_new_preset), BtnStyle.TONAL) { newPreset() }, lp(top = c.dp(8)))
            list.addView(card); return
        }
        items.forEach { p ->
            val isActive = p.id == active?.id
            val (card, inner) = c.card()
            if (isActive) {
                card.setCardBackgroundColor(c.color(com.google.android.material.R.attr.colorPrimaryContainer))
            }
            val rowMain = c.row()
            val textCol = c.column()
            textCol.addView(c.title(Lang.presetName(c, p)).apply {
                if (isActive) setTextColor(c.color(com.google.android.material.R.attr.colorOnPrimaryContainer))
            })
            textCol.addView(c.caption(summary(p)).apply {
                if (isActive) setTextColor(c.color(com.google.android.material.R.attr.colorOnPrimaryContainer))
            }, lp(top = c.dp(2)))
            rowMain.addView(textCol, lp(0, WRAP, weight = 1f).apply { marginEnd = c.dp(8) })
            rowMain.addView(c.button(
                c.getString(if (isActive) R.string.btn_active else R.string.btn_apply),
                if (isActive) BtnStyle.FILLED else BtnStyle.OUTLINED
            ) {
                BoostController.applyPreset(p.id)
            }, lp(WRAP, WRAP))
            rowMain.addView(c.iconButton(R.drawable.ic_more_vert, c.getString(R.string.cd_preset_menu, Lang.presetName(c, p))) { v -> menu(v, p) })
            inner.addView(rowMain)
            list.addView(card)
        }
    }

    private fun summary(p: PresetEntity): String {
        val c = a
        val parts = mutableListOf(
            c.getString(R.string.percent_label_fmt, p.boostPercent),
            Lang.balance(c, BalanceMode.parse(p.balance))
        )
        if (p.voiceBoost) parts += c.getString(R.string.voice_boost)
        if (p.bassStrength > 0) parts += c.getString(R.string.bass_fmt, p.bassStrength / 10)
        if (BoostMath.decodeLevels(p.eqLevels).any { it != 0 }) parts += c.getString(R.string.eq_custom)
        return parts.joinToString(" · ")
    }

    private fun menu(anchor: View, p: PresetEntity) {
        val c = a
        val menuWidth = c.dp(224)
        val edgeMargin = c.dp(12)
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(6), c.dp(8), c.dp(6), c.dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = c.dp(18).toFloat()
                setColor(c.color(com.google.android.material.R.attr.colorSurfaceContainerHighest))
            }
            elevation = c.dp(8).toFloat()
        }
        val pw = PopupWindow(box, menuWidth, WRAP, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = c.dp(8).toFloat()
        }
        fun addItem(labelRes: Int, destructive: Boolean = false, action: () -> Unit) {
            val tv = TextView(c).apply {
                text = c.getString(labelRes)
                textSize = 15f
                gravity = Gravity.CENTER_VERTICAL
                minHeight = c.dp(46)
                setPadding(c.dp(16), c.dp(10), c.dp(16), c.dp(10))
                setTextColor(c.color(if (destructive) com.google.android.material.R.attr.colorError else com.google.android.material.R.attr.colorOnSurface))
                val outValue = android.util.TypedValue()
                c.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
                setBackgroundResource(outValue.resourceId)
                setOnClickListener { pw.dismiss(); action() }
            }
            box.addView(tv, lp(MATCH, WRAP))
        }
        addItem(R.string.menu_edit) { edit(p) }
        addItem(R.string.menu_rename) { rename(p) }
        addItem(R.string.menu_duplicate) { duplicate(p) }
        if (p.defaultKey != Repository.KEY_NORMAL) {
            addItem(R.string.menu_delete, destructive = true) { delete(p) }
        }
        // Edge-aligned positioning with fixed 12dp screen-edge margin
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val screenW = c.resources.displayMetrics.widthPixels
        val x = (screenW - menuWidth - edgeMargin).coerceAtLeast(edgeMargin)
        val y = loc[1] + anchor.height + c.dp(4)
        pw.showAtLocation(anchor, Gravity.TOP or Gravity.START, x, y)
    }

    private suspend fun nameError(name: String, exceptId: Long): String? = when (repo.checkName(name, exceptId)) {
        Repository.NameCheck.OK -> null
        Repository.NameCheck.EMPTY -> a.getString(R.string.err_name_empty)
        Repository.NameCheck.TOO_LONG -> a.getString(R.string.err_name_long)
        Repository.NameCheck.DUPLICATE -> a.getString(R.string.err_name_duplicate)
    }

    private fun newPreset() {
        a.inputDialog(a.getString(R.string.new_preset_title), a.getString(R.string.preset_name_hint), "",
            validate = { nameError(it, 0) },
            onOk = { name ->
                a.lifecycleScope.launch {
                    val id = repo.createPreset(name, BoostController.current.params())
                    BoostController.applyPreset(id)
                }
            }, scope = a.lifecycleScope)
    }

    private fun rename(p: PresetEntity) {
        a.inputDialog(a.getString(R.string.menu_rename), a.getString(R.string.preset_name_hint), Lang.presetName(a, p),
            validate = { nameError(it, p.id) },
            onOk = { name -> a.lifecycleScope.launch { repo.updatePreset(p.copy(name = name)); BoostController.refreshActivePreset() } },
            scope = a.lifecycleScope)
    }

    private fun duplicate(p: PresetEntity) {
        val base = a.getString(R.string.copy_of_fmt, Lang.presetName(a, p)).take(40)
        a.inputDialog(a.getString(R.string.menu_duplicate), a.getString(R.string.preset_name_hint), base,
            validate = { nameError(it, 0) },
            onOk = { name -> a.lifecycleScope.launch { repo.duplicate(p, name) } },
            scope = a.lifecycleScope)
    }

    private fun delete(p: PresetEntity) {
        val c = a
        val isActive = BoostController.activePreset.value?.id == p.id
        val msg = if (isActive) c.getString(R.string.delete_active_msg, Lang.presetName(c, p)) else c.getString(R.string.delete_msg, Lang.presetName(c, p))
        c.confirm(c.getString(R.string.delete_title), msg, c.getString(R.string.menu_delete), destructive = true) {
            a.lifecycleScope.launch {
                repo.deletePreset(p.id)
                BoostController.onPresetDeleted(p.id)
            }
        }
    }

    /** Edit every value of a preset; the same record is updated. */
    private fun edit(p: PresetEntity) {
        val c = a
        a.lifecycleScope.launch {
            val info = withContext(Dispatchers.Default) { AudioEngine.eqInfo(c) }
            val limit = BoostController.current.safetyLimit
            val highOk = BoostController.current.highAccepted
            val maxAllowed = if (highOk) limit else minOf(limit, BoostMath.HIGH_MARK_PERCENT)
            val col = c.column(24, 8)
            val til = TextInputLayout(c).apply {
                hint = c.getString(R.string.preset_name_hint)
                boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
                boxBackgroundColor = c.color(com.google.android.material.R.attr.colorSurfaceVariant)
                boxStrokeWidth = 0
                boxStrokeWidthFocused = 0
                setBoxCornerRadii(c.dp(14).toFloat(), c.dp(14).toFloat(), c.dp(14).toFloat(), c.dp(14).toFloat())
            }
            val et = TextInputEditText(til.context).apply { setText(Lang.presetName(c, p)); setSingleLine() }
            til.addView(et)
            col.addView(til)
            val boostLabel = c.text(c.getString(R.string.boost_value_fmt, p.boostPercent.coerceAtMost(maxAllowed)))
            col.addView(boostLabel, lp(top = c.dp(12)))
            val boost = c.slider(0f, maxAllowed.toFloat(), 1f, p.boostPercent.coerceAtMost(maxAllowed).toFloat(), c.getString(R.string.cd_boost_slider))
            boost.addOnChangeListener { _, v, _ -> boostLabel.text = c.getString(R.string.boost_value_fmt, v.toInt()) }
            col.addView(boost)
            if (!highOk) col.addView(c.caption(c.getString(R.string.preset_high_note, BoostMath.HIGH_MARK_PERCENT)))
            val modes = BalanceMode.entries
            var mode = BalanceMode.parse(p.balance)
            col.addView(c.text(c.getString(R.string.balance_title)), lp(top = c.dp(12)))
            col.addView(c.toggleGroup(modes.map { Lang.balance(c, it) }, modes.indexOf(mode)) { mode = modes[it] })
            var voice = p.voiceBoost
            col.addView(c.switchRow(c.getString(R.string.voice_boost), voice) { voice = it }, lp(top = c.dp(8)))
            val bassLabel = c.text(c.getString(R.string.bass_fmt, p.bassStrength / 10))
            val bass = c.slider(0f, 100f, 1f, p.bassStrength / 10f, c.getString(R.string.cd_bass_slider))
            bass.addOnChangeListener { _, v, _ -> bassLabel.text = c.getString(R.string.bass_fmt, v.toInt()) }
            col.addView(bassLabel, lp(top = c.dp(8)))
            col.addView(bass)
            if (!info.bassSupported) { bass.isEnabled = false; col.addView(c.caption(c.getString(R.string.not_supported_phone))) }
            val useEq = c.switchRow(c.getString(R.string.preset_use_current_eq), false) {}
            col.addView(useEq, lp(top = c.dp(8)))
            val scroll = android.widget.ScrollView(c).apply { addView(col) }
            val d = MaterialAlertDialogBuilder(c).setTitle(R.string.menu_edit).setView(scroll)
                .setPositiveButton(R.string.save, null).setNegativeButton(R.string.cancel, null).create()
            d.setOnShowListener {
                d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).onClickOnce {
                    val name = et.text?.toString().orEmpty()
                    a.lifecycleScope.launch {
                        // A built-in preset keeps its translated name unless the user really renamed it.
                        val unchangedDefault = p.defaultKey != null && p.name.isBlank() && name.trim() == Lang.presetName(c, p)
                        val err = if (unchangedDefault) null else nameError(name, p.id)
                        if (err != null) { til.error = err; return@launch }
                        val updated = p.copy(
                            name = if (unchangedDefault) "" else name.trim(),
                            boostPercent = boost.value.toInt(), balance = mode.name, voiceBoost = voice,
                            bassStrength = if (info.bassSupported) bass.value.toInt() * 10 else p.bassStrength,
                            eqLevels = if (useEq.isChecked) BoostController.current.eqLevels else p.eqLevels
                        )
                        repo.updatePreset(updated)
                        BoostController.onPresetEdited(updated)
                        d.dismiss()
                    }
                }
            }
            d.show()
        }
    }

    override fun onShow() {}
}
