package com.kaushal.vmsoundbooster.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.content.ContextCompat
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.util.Lang
import kotlin.math.abs

/**
 * Floating button above other apps ("Display over other apps"). Drag to move (position remembered),
 * tap for the compact panel, long-press or the close button to hide it.
 */
class OverlayBubble(private val service: Context) {
    private val ctx: Context = ContextThemeWrapper(Lang.wrap(service), R.style.Theme_VMSB)
    private val wm = service.getSystemService(WindowManager::class.java)
    private val density = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panel: View? = null
    private var panelSwitch: MaterialSwitch? = null
    private var panelSlider: Slider? = null
    private var panelValue: TextView? = null
    private var panelPreset: TextView? = null
    private var updating = false

    private val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (bubble != null) return
        val s = BoostController.current
        val size = dp(56)
        val tv = TextView(ctx).apply {
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(ContextCompat.getColor(ctx, R.color.on_accent))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ContextCompat.getColor(ctx, R.color.accent)) }
            elevation = dp(6).toFloat()
            contentDescription = ctx.getString(R.string.cd_bubble)
            isFocusable = true
        }
        val metrics = ctx.resources.displayMetrics
        val lp = WindowManager.LayoutParams(size, size, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (s.floatX < 0) metrics.widthPixels - size - dp(8) else s.floatX.coerceIn(0, metrics.widthPixels - size)
            y = s.floatY.coerceIn(0, (metrics.heightPixels - size).coerceAtLeast(0))
        }
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        var longPressed = false
        val longPress = Runnable { longPressed = true; hideByUser() }
        tv.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false; longPressed = false
                    v.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong() + 300) }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) { moved = true; v.removeCallbacks(longPress) }
                    if (moved) {
                        lp.x = (startX + dx).toInt().coerceIn(0, metrics.widthPixels - size)
                        lp.y = (startY + dy).toInt().coerceIn(0, metrics.heightPixels - size)
                        try { wm.updateViewLayout(v, lp) } catch (_: Throwable) {}
                    }
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(longPress)
                    if (moved) BoostController.saveBubblePosition(lp.x, lp.y)
                    else if (!longPressed) { v.performClick(); togglePanel() }
                }
                MotionEvent.ACTION_CANCEL -> v.removeCallbacks(longPress)
            }
            true
        }
        try { wm.addView(tv, lp); bubble = tv; bubbleParams = lp } catch (t: Throwable) { bubble = null }
        refresh()
    }

    private fun hideByUser() {
        BoostController.setFloating(false)
        hide()
    }

    private fun togglePanel() { if (panel == null) showPanel() else closePanel() }

    @SuppressLint("ClickableViewAccessibility")
    private fun showPanel() {
        val pad = dp(16)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(8), pad, pad)
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(ContextCompat.getColor(ctx, R.color.surface_overlay)) }
            elevation = dp(8).toFloat()
        }
        val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.app_name); textSize = 16f
            setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_overlay))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(ContextCompat.getColor(ctx, R.color.on_surface_overlay))
            background = null
            contentDescription = ctx.getString(R.string.cd_close_panel)
            setOnClickListener { closePanel() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(header)

        val sw = MaterialSwitch(ctx).apply {
            text = ctx.getString(R.string.boost_switch)
            setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_overlay))
            minHeight = dp(48)
            setOnCheckedChangeListener { _, on -> if (!updating) BoostController.setEnabled(on) }
        }
        root.addView(sw)
        val value = TextView(ctx).apply { textSize = 14f; setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_overlay)) }
        root.addView(value)
        val slider = Slider(ctx).apply {
            valueFrom = 0f; stepSize = 1f
            contentDescription = ctx.getString(R.string.cd_boost_slider)
            addOnChangeListener { _, v, fromUser ->
                if (fromUser && !updating) {
                    // The floating panel never goes above the high marker without the warning (open the app for that).
                    val r = BoostController.requestBoost(v.toInt(), persist = false)
                    if (r == BoostController.SetResult.NEEDS_HIGH_WARNING) {
                        updating = true; setValue(BoostMath.HIGH_MARK_PERCENT.toFloat()); updating = false
                        BoostController.requestBoost(BoostMath.HIGH_MARK_PERCENT, persist = false)
                        this@OverlayBubble.panelValue?.text = ctx.getString(R.string.high_open_app)
                    }
                }
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {}
                override fun onStopTrackingTouch(slider: Slider) {
                    BoostController.commitSettings()
                }
            })
        }
        root.addView(slider)
        val presetRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val presetName = TextView(ctx).apply { textSize = 14f; setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_overlay)) }
        presetRow.addView(presetName, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        presetRow.addView(Button(ctx).apply {
            text = ctx.getString(R.string.btn_next_preset); minHeight = dp(48)
            setOnClickListener { BoostController.nextPreset() }
        })
        root.addView(presetRow)
        root.addView(Button(ctx).apply {
            text = ctx.getString(R.string.btn_reset_normal); minHeight = dp(48)
            setOnClickListener { BoostController.resetToNormal() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val metrics = ctx.resources.displayMetrics
        val width = dp(300).coerceAtMost(metrics.widthPixels - dp(16))
        val lp = WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            val b = bubbleParams
            x = ((b?.x ?: 0) - width / 2).coerceIn(dp(8), metrics.widthPixels - width - dp(8))
            y = ((b?.y ?: 0) + dp(64)).coerceAtMost(metrics.heightPixels - dp(360)).coerceAtLeast(dp(24))
        }
        root.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { closePanel(); true } else false }
        try { wm.addView(root, lp); panel = root } catch (_: Throwable) { panel = null; return }
        panelSwitch = sw; panelSlider = slider; panelValue = value; panelPreset = presetName
        refresh()
    }

    private fun closePanel() {
        panel?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        panel = null; panelSwitch = null; panelSlider = null; panelValue = null; panelPreset = null
    }

    fun refresh() {
        val c = ctx
        val s = BoostController.current
        bubble?.text = if (s.enabled) c.getString(R.string.percent_fmt, s.boostPercent) else c.getString(R.string.state_off_short)
        bubble?.contentDescription = c.getString(R.string.cd_bubble_state,
            if (s.enabled) c.getString(R.string.percent_fmt, s.boostPercent) else c.getString(R.string.state_off))
        updating = true
        panelSwitch?.isChecked = s.enabled
        panelSlider?.let { sl ->
            sl.valueTo = s.safetyLimit.toFloat()
            if (!sl.isPressed) sl.value = s.boostPercent.coerceIn(0, s.safetyLimit).toFloat()
            sl.isEnabled = s.enabled
        }
        panelValue?.text = c.getString(R.string.boost_value_fmt, s.boostPercent)
        panelPreset?.text = c.getString(R.string.preset_label_fmt, Lang.presetName(c, BoostController.activePreset.value))
        updating = false
    }

    fun hide() {
        closePanel()
        bubble?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        bubble = null
    }
}
