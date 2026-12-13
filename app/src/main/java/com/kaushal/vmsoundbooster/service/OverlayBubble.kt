package com.kaushal.vmsoundbooster.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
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
 * Compact floating dot above other apps ("Display over other apps") with Auto-Fade + Edge-Peek.
 * Drag to move (position remembered), tap for the sleek mini control card, long-press to hide.
 */
class OverlayBubble(private val service: Context) {
    private val ctx: Context = ContextThemeWrapper(Lang.wrap(service), R.style.Theme_VMSB)
    private val wm = service.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panel: View? = null
    private var panelStatusDot: View? = null
    private var panelSwitch: MaterialSwitch? = null
    private var panelSlider: Slider? = null
    private var panelMinus: TextView? = null
    private var panelPlus: TextView? = null
    private var panelValue: TextView? = null
    private var panelPreset: TextView? = null
    private val panelLimitButtons = mutableMapOf<Int, TextView>()
    private var updating = false

    private val fadeRunnable = Runnable { applyEdgeFade() }

    private val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun pillBg(fillColor: Int, strokeColor: Int? = null, radiusDp: Int = 20): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fillColor)
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    private fun circleBg(fillColor: Int, strokeColor: Int? = null, strokeDp: Float = 1.5f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            if (strokeColor != null) setStroke((strokeDp * density).toInt(), strokeColor)
        }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (bubble != null) return
        val s = BoostController.current
        val size = dp(44)
        val tv = TextView(ctx).apply {
            gravity = Gravity.CENTER
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_overlay))
            background = circleBg(
                ContextCompat.getColor(ctx, R.color.surface_overlay),
                ContextCompat.getColor(ctx, R.color.accent)
            )
            elevation = dp(6).toFloat()
            contentDescription = ctx.getString(R.string.cd_bubble)
            isFocusable = true
        }
        val metrics = ctx.resources.displayMetrics
        val lp = WindowManager.LayoutParams(size, size, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (s.floatX < 0) metrics.widthPixels - size - dp(6) else s.floatX.coerceIn(0, metrics.widthPixels - size)
            y = s.floatY.coerceIn(0, (metrics.heightPixels - size).coerceAtLeast(0))
        }
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        var longPressed = false
        val longPress = Runnable { longPressed = true; hideByUser() }
        tv.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wakeBubble(scheduleNext = false)
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    moved = false; longPressed = false
                    v.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong() + 300)
                }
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
                    if (moved) {
                        BoostController.saveBubblePosition(lp.x, lp.y)
                        scheduleFade()
                    } else if (!longPressed) {
                        v.performClick()
                        togglePanel()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPress)
                    scheduleFade()
                }
            }
            true
        }
        try { wm.addView(tv, lp); bubble = tv; bubbleParams = lp } catch (_: Throwable) { bubble = null; return }
        refresh()
        scheduleFade()
    }

    private fun wakeBubble(scheduleNext: Boolean = true) {
        mainHandler.removeCallbacks(fadeRunnable)
        bubble?.let { b ->
            b.animate().cancel()
            b.alpha = 1f
            b.translationX = 0f
        }
        if (scheduleNext && panel == null) scheduleFade()
    }

    private fun scheduleFade() {
        mainHandler.removeCallbacks(fadeRunnable)
        if (panel == null && bubble != null) {
            mainHandler.postDelayed(fadeRunnable, FADE_DELAY_MS)
        }
    }

    private fun applyEdgeFade() {
        if (panel != null) return
        val b = bubble ?: return
        val lp = bubbleParams ?: return
        val w = ctx.resources.displayMetrics.widthPixels
        val onRight = (lp.x + b.width / 2) >= w / 2
        val shift = (if (onRight) dp(14) else -dp(14)).toFloat()
        b.animate().alpha(0.32f).translationX(shift).setDuration(260).start()
    }

    private fun hideByUser() {
        BoostController.setFloating(false)
        hide()
    }

    private fun togglePanel() { if (panel == null) showPanel() else closePanel() }

    private fun makeActionPill(text: String, bgColor: Int, fgColor: Int, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(fgColor)
            background = pillBg(bgColor, radiusDp = 16)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            minHeight = dp(40)
            setOnClickListener { onClick() }
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun showPanel() {
        wakeBubble(scheduleNext = false)
        val pad = dp(14)
        val onSurface = ContextCompat.getColor(ctx, R.color.on_surface_overlay)
        val cardBg = ContextCompat.getColor(ctx, R.color.surface_overlay)
        val outlineVariant = ContextCompat.getColor(ctx, R.color.outline_variant)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(10), pad, pad)
            background = pillBg(cardBg, strokeColor = outlineVariant, radiusDp = 24)
            elevation = dp(12).toFloat()
        }

        // ---- Header: status dot + title + switch + close ----
        val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val statusDot = View(ctx).apply {
            background = circleBg(ContextCompat.getColor(ctx, R.color.accent), strokeColor = null, strokeDp = 0f)
        }
        header.addView(statusDot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
        header.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.app_name)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val sw = MaterialSwitch(ctx).apply {
            contentDescription = ctx.getString(R.string.cd_boost_switch)
            setOnCheckedChangeListener { _, on -> if (!updating) BoostController.setEnabled(on) }
        }
        header.addView(sw)
        header.addView(ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(onSurface)
            background = null
            contentDescription = ctx.getString(R.string.cd_close_panel)
            setOnClickListener { closePanel() }
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4) })
        root.addView(header)

        // ---- Value badge + Quick Limit Pills (100% / 150% / 200%) ----
        val valRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val value = TextView(ctx).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(ctx, R.color.on_primary_container))
            background = pillBg(ContextCompat.getColor(ctx, R.color.primary_container), radiusDp = 14)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        valRow.addView(value)
        val spacer = View(ctx)
        valRow.addView(spacer, LinearLayout.LayoutParams(0, 0, 1f))

        panelLimitButtons.clear()
        BoostMath.SAFETY_LIMITS.forEach { limit ->
            val chip = TextView(ctx).apply {
                text = ctx.getString(R.string.percent_fmt, limit)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(6), dp(8), dp(6))
                minHeight = dp(32)
                setOnClickListener { BoostController.setSafetyLimit(limit) }
            }
            panelLimitButtons[limit] = chip
            valRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(4) })
        }
        root.addView(valRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        // ---- Slider row: [-]  [====o====]  [+] ----
        val sliderRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val stepBg = ContextCompat.getColor(ctx, R.color.surface_variant)
        val minus = TextView(ctx).apply {
            text = "−"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(onSurface)
            background = circleBg(stepBg, strokeColor = null, strokeDp = 0f)
            contentDescription = ctx.getString(R.string.cd_boost_down)
            setOnClickListener { BoostController.step(-BoostService.STEP_NOTIF) }
        }
        val slider = Slider(ctx).apply {
            valueFrom = 0f; stepSize = 1f
            contentDescription = ctx.getString(R.string.cd_boost_slider)
            setLabelFormatter { ctx.getString(R.string.percent_fmt, it.toInt()) }
            addOnChangeListener { _, v, fromUser ->
                if (fromUser && !updating) {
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
                override fun onStopTrackingTouch(slider: Slider) { BoostController.commitSettings() }
            })
        }
        val plus = TextView(ctx).apply {
            text = "+"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(onSurface)
            background = circleBg(stepBg, strokeColor = null, strokeDp = 0f)
            contentDescription = ctx.getString(R.string.cd_boost_up)
            setOnClickListener { BoostController.step(+BoostService.STEP_NOTIF) }
        }
        sliderRow.addView(minus, LinearLayout.LayoutParams(dp(38), dp(38)))
        sliderRow.addView(slider, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        sliderRow.addView(plus, LinearLayout.LayoutParams(dp(38), dp(38)))
        root.addView(sliderRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        // ---- Bottom Action Row: Preset | Reset | Exit ----
        val actionRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val presetBtn = makeActionPill(
            "",
            ContextCompat.getColor(ctx, R.color.secondary_container),
            ContextCompat.getColor(ctx, R.color.on_secondary_container)
        ) { BoostController.nextPreset() }
        val resetBtn = makeActionPill(
            ctx.getString(R.string.btn_reset_short),
            ContextCompat.getColor(ctx, R.color.surface_variant),
            onSurface
        ) { BoostController.resetToNormal() }
        val exitBtn = makeActionPill(
            ctx.getString(R.string.btn_exit_short),
            ContextCompat.getColor(ctx, R.color.error_container),
            ContextCompat.getColor(ctx, R.color.on_error_container)
        ) { BoostController.exitApp() }

        actionRow.addView(presetBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.5f))
        actionRow.addView(resetBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        actionRow.addView(exitBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        root.addView(actionRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        val metrics = ctx.resources.displayMetrics
        val width = dp(300).coerceAtMost(metrics.widthPixels - dp(16))
        val lp = WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            val b = bubbleParams
            x = ((b?.x ?: 0) - width / 2).coerceIn(dp(8), metrics.widthPixels - width - dp(8))
            y = ((b?.y ?: 0) + dp(52)).coerceAtMost(metrics.heightPixels - dp(280)).coerceAtLeast(dp(24))
        }
        root.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { closePanel(); true } else false }
        try { wm.addView(root, lp); panel = root } catch (_: Throwable) { panel = null; scheduleFade(); return }
        panelStatusDot = statusDot
        panelSwitch = sw
        panelSlider = slider
        panelMinus = minus
        panelPlus = plus
        panelValue = value
        panelPreset = presetBtn
        refresh()
    }

    private fun closePanel() {
        panel?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        panel = null
        panelStatusDot = null
        panelSwitch = null
        panelSlider = null
        panelMinus = null
        panelPlus = null
        panelValue = null
        panelPreset = null
        panelLimitButtons.clear()
        scheduleFade()
    }

    fun refresh() {
        val c = ctx
        val s = BoostController.current
        bubble?.apply {
            text = if (s.enabled) c.getString(R.string.percent_fmt, s.boostPercent) else c.getString(R.string.state_off_short)
            contentDescription = c.getString(R.string.cd_bubble_state,
                if (s.enabled) c.getString(R.string.percent_fmt, s.boostPercent) else c.getString(R.string.state_off))
            background = circleBg(
                ContextCompat.getColor(c, R.color.surface_overlay),
                ContextCompat.getColor(c, if (s.enabled) R.color.accent else R.color.outline)
            )
        }
        panelStatusDot?.background = circleBg(
            ContextCompat.getColor(c, if (s.enabled) R.color.accent else R.color.outline),
            strokeColor = null,
            strokeDp = 0f
        )
        updating = true
        panelSwitch?.isChecked = s.enabled
        panelSlider?.let { sl ->
            sl.valueTo = s.safetyLimit.toFloat()
            if (!sl.isPressed) sl.value = s.boostPercent.coerceIn(0, s.safetyLimit).toFloat()
            sl.isEnabled = s.enabled
        }
        panelMinus?.isEnabled = s.enabled
        panelPlus?.isEnabled = s.enabled
        panelValue?.text = c.getString(R.string.percent_fmt, s.boostPercent)
        panelPreset?.text = Lang.presetName(c, BoostController.activePreset.value)

        val activeBg = ContextCompat.getColor(c, R.color.primary)
        val activeFg = ContextCompat.getColor(c, R.color.on_primary)
        val inactiveBg = ContextCompat.getColor(c, R.color.surface_variant)
        val inactiveFg = ContextCompat.getColor(c, R.color.on_surface_variant)
        val outline = ContextCompat.getColor(c, R.color.outline_variant)
        panelLimitButtons.forEach { (limit, chip) ->
            val selected = s.safetyLimit == limit
            chip.background = pillBg(if (selected) activeBg else inactiveBg, strokeColor = if (selected) null else outline, radiusDp = 12)
            chip.setTextColor(if (selected) activeFg else inactiveFg)
        }
        updating = false
    }

    fun hide() {
        mainHandler.removeCallbacks(fadeRunnable)
        closePanel()
        bubble?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        bubble = null
    }

    companion object {
        private const val FADE_DELAY_MS = 3500L
    }
}
