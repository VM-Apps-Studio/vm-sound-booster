package com.kaushal.vmsoundbooster.ui

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.Slider
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.audio.EqInfo
import com.kaushal.vmsoundbooster.core.BoostController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Equalizer (only the bands this phone really reports) and Bass Boost. */
class EqPage(private val a: MainActivity) : MainActivity.Page {
    override val view: View
    private val col: LinearLayout
    private var info: EqInfo? = null
    private val sliders = mutableListOf<VerticalSlider>()
    private val dbLabels = mutableListOf<TextView>()
    private var presetChips: ChipGroup? = null
    private var bassSlider: Slider? = null
    private var bassLabel: TextView? = null
    private var offNote: TextView? = null

    init {
        col = a.column(16, 8)
        view = col
        col.addView(a.progress())
        a.lifecycleScope.launch {
            val i = withContext(Dispatchers.Default) { AudioEngine.eqInfo(a) }
            info = i
            build(i)
            with(a) { BoostController.settings.collectOnStart { bind() } }
        }
    }

    private fun build(i: EqInfo) {
        val c = a
        col.removeAllViews()
        offNote = c.caption(c.getString(R.string.eq_off_note)).also { col.addView(it, lp(bottom = c.dp(8))) }

        val (eqCard, ec) = c.card()
        ec.addView(c.title(c.getString(R.string.eq_title)))
        if (i.bandCount == 0) {
            ec.addView(c.text(c.getString(R.string.eq_unavailable)), lp(top = c.dp(8)))
            ec.addView(c.button(c.getString(R.string.btn_open_diagnostics), BtnStyle.TONAL) {
                a.startActivity(android.content.Intent(a, DiagnosticsActivity::class.java))
            }, lp(top = c.dp(8)))
        } else {
            ec.addView(c.caption(c.getString(R.string.eq_bands_fmt, i.bandCount, BoostMath.formatDb(i.minMb), BoostMath.formatDb(i.maxMb))))
            val bands = c.row().apply { gravity = Gravity.CENTER_HORIZONTAL }
            for (b in 0 until i.bandCount) {
                val bc = c.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
                val db = c.text("0.0 dB", R.style.TextAppearance_VMSB_Label).apply { gravity = Gravity.CENTER; maxLines = 1 }
                val freq = BoostMath.formatHz(i.centersMilliHz[b])
                val vs = VerticalSlider(c).apply {
                    min = i.minMb; max = i.maxMb; step = 50
                    label = c.getString(R.string.cd_band_fmt, freq)
                    onChange = { v, fromUser ->
                        db.text = BoostMath.formatDb(v)
                        if (fromUser) {
                            presetChips?.clearCheck()
                            BoostController.setEq(sliders.map { it.value }, persist = false)
                        }
                    }
                    onStopTracking = { BoostController.commitSettings() }
                }
                bc.addView(db, lp(WRAP, WRAP))
                bc.addView(vs, LinearLayout.LayoutParams(MATCH, c.dp(200)))
                bc.addView(c.caption(freq).apply { gravity = Gravity.CENTER; maxLines = 2 }, lp(WRAP, WRAP))
                bands.addView(bc, LinearLayout.LayoutParams(0, WRAP, 1f))
                sliders += vs; dbLabels += db
            }
            ec.addView(bands, lp(top = c.dp(8)))
            ec.addView(c.button(c.getString(R.string.btn_reset_eq), BtnStyle.OUTLINED) {
                presetChips?.clearCheck()
                BoostController.setEq(List(i.bandCount) { 0 })
            }, lp(top = c.dp(8)))
            if (i.presetNames.isNotEmpty()) {
                ec.addView(c.text(c.getString(R.string.eq_device_presets)), lp(top = c.dp(12)))
                val chips = ChipGroup(c).apply { isSingleSelection = true }
                val chipBg = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(c.color(com.google.android.material.R.attr.colorPrimary), c.color(com.google.android.material.R.attr.colorSurfaceVariant))
                )
                val chipFg = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(c.color(com.google.android.material.R.attr.colorOnPrimary), c.color(com.google.android.material.R.attr.colorOnSurface))
                )
                i.presetNames.forEachIndexed { idx, name ->
                    chips.addView(Chip(c).apply {
                        id = View.generateViewId()
                        text = name
                        minHeight = c.dp(48)
                        isCheckable = true
                        isCheckedIconVisible = true
                        checkedIconTint = ColorStateList.valueOf(c.color(com.google.android.material.R.attr.colorOnPrimary))
                        chipBackgroundColor = chipBg
                        setTextColor(chipFg)
                        chipStrokeWidth = c.dp(1).toFloat()
                        chipStrokeColor = ColorStateList.valueOf(c.color(com.google.android.material.R.attr.colorOutline))
                        onClickOnce {
                            isChecked = true
                            a.lifecycleScope.launch {
                                val levels = withContext(Dispatchers.Default) { AudioEngine.devicePresetLevels(a, idx) }
                                if (levels != null) BoostController.setEq(levels)
                                else {
                                    chips.clearCheck()
                                    a.info(a.getString(R.string.eq_title), a.getString(R.string.eq_preset_failed))
                                }
                            }
                        }
                    })
                }
                presetChips = chips
                ec.addView(chips)
            }
            ec.addView(c.caption(c.getString(R.string.eq_voice_note)), lp(top = c.dp(8)))
        }
        col.addView(eqCard)

        val (bassCard, bc) = c.card()
        bc.addView(c.title(c.getString(R.string.bass_title)))
        val lbl = c.text(c.getString(R.string.bass_fmt, 0))
        bc.addView(lbl, lp(top = c.dp(8)))
        val sl = c.slider(0f, 100f, 1f, 0f, c.getString(R.string.cd_bass_slider))
        sl.setLabelFormatter { c.getString(R.string.percent_fmt, it.toInt()) }
        sl.addOnChangeListener { _, v, fromUser ->
            lbl.text = c.getString(R.string.bass_fmt, v.toInt())
            if (fromUser) BoostController.setBass(v.toInt() * 10, persist = false)
        }
        sl.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            override fun onStopTrackingTouch(slider: Slider) {
                BoostController.commitSettings()
            }
        })
        bc.addView(sl)
        if (!i.bassSupported) {
            sl.isEnabled = false
            bc.addView(c.statusChip(c.getString(R.string.not_supported_phone), false), lp(WRAP, WRAP, top = c.dp(4)))
        }
        bassSlider = sl; bassLabel = lbl
        col.addView(bassCard)
    }

    private fun bind() {
        val i = info ?: return
        val s = BoostController.current
        offNote?.gone(s.enabled)
        val levels = BoostMath.fitBands(BoostMath.decodeLevels(s.eqLevels), i.bandCount)
        sliders.forEachIndexed { idx, vs -> if (!vs.isPressed) vs.setLevel(levels[idx]); dbLabels[idx].text = BoostMath.formatDb(vs.value) }
        bassSlider?.let { if (!it.isPressed) it.value = (s.bassStrength / 10).coerceIn(0, 100).toFloat() }
    }

    private fun View.gone(g: Boolean) { visibility = if (g) View.GONE else View.VISIBLE }
}
