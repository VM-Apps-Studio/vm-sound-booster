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
import com.google.android.material.slider.Slider
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.ui.ThemeEngine
import com.kaushal.vmsoundbooster.ui.VmSwitch
import com.kaushal.vmsoundbooster.ui.color
import com.kaushal.vmsoundbooster.util.Lang
import kotlin.math.abs

/**
 * UI Engine v2.0 floating dot & mini control card above other apps.
 * Dynamically follows the active Light/Dark/System mode, 6+1 Dynamic accent color, and AMOLED Pure Black.
 * Features Auto-Fade + Edge-Peek, slim 44x24dp VmSwitch, sleek tickless Slider, and borderless tonal surfaces.
 */
class OverlayBubble(private val service: Context) {
    private var ctx: Context = buildThemedContext()
    private val wm = service.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density get() = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private var activeThemeKey = themeSignature()
    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panel: View? = null
    private var panelStatusDot: View? = null
    private var panelSwitch: VmSwitch? = null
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

    private fun themeSignature(): String {
        val s = BoostController.current
        return "${s.theme}|${s.accentScheme}|${s.amoled}|${s.language}"
    }

    private fun buildThemedContext(): Context = ThemeEngine.wrapContext(Lang.wrap(service))

    private fun pillBg(fillColor: Int, strokeColor: Int? = null, radiusDp: Int = 18): GradientDrawable =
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
        ctx = buildThemedContext()
        activeThemeKey = themeSignature()
        val s = BoostController.current
        val size = dp(42)
        val tv = TextView(ctx).apply {
            gravity = Gravity.CENTER
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ctx.color(com.google.android.material.R.attr.colorOnSurface))
            background = circleBg(
                ctx.color(com.google.android.material.R.attr.colorSurfaceContainer),
                ctx.color(if (s.enabled) com.google.android.material.R.attr.colorPrimary else com.google.android.material.R.attr.colorOutlineVariant)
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
            includeFontPadding = false
            setTextColor(fgColor)
            background = pillBg(bgColor, radiusDp = 12)
            setPadding(dp(10), dp(9), dp(10), dp(9))
            minimumHeight = dp(36)
            setOnClickListener { onClick() }
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun showPanel() {
        wakeBubble(scheduleNext = false)
        val pad = dp(14)
        val onSurface = ctx.color(com.google.android.material.R.attr.colorOnSurface)
        val cardBg = ctx.color(com.google.android.material.R.attr.colorSurfaceContainer)
        val variantBg = ctx.color(com.google.android.material.R.attr.colorSurfaceVariant)
        val primary = ctx.color(com.google.android.material.R.attr.colorPrimary)
        val primaryContainer = ctx.color(com.google.android.material.R.attr.colorPrimaryContainer)
        val onPrimaryContainer = ctx.color(com.google.android.material.R.attr.colorOnPrimaryContainer)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(10), pad, dp(12))
            // Pure borderless tonal floating card (UI Engine v2.0)
            background = pillBg(cardBg, strokeColor = null, radiusDp = 22)
            elevation = dp(12).toFloat()
        }

        // ---- Header: status dot + title + slim VmSwitch (44x24dp) + close ----
        val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val statusDot = View(ctx).apply {
            background = circleBg(primary, strokeColor = null, strokeDp = 0f)
        }
        header.addView(statusDot, LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(8) })
        header.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.app_name)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            setTextColor(onSurface)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val sw = VmSwitch(ctx, BoostController.current.enabled).apply {
            contentDescription = ctx.getString(R.string.cd_boost_switch)
            setOnCheckedChangeListener { on -> if (!updating) BoostController.setEnabled(on) }
        }
        header.addView(sw, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        header.addView(ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(onSurface)
            background = null
            contentDescription = ctx.getString(R.string.cd_close_panel)
            setOnClickListener { closePanel() }
        }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(6) })
        root.addView(header)

        // ---- Value badge + borderless 100% / 150% / 200% limit pills ----
        val valRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val value = TextView(ctx).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            setTextColor(onPrimaryContainer)
            background = pillBg(primaryContainer, radiusDp = 12)
            setPadding(dp(11), dp(5), dp(11), dp(5))
        }
        valRow.addView(value)
        valRow.addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))

        panelLimitButtons.clear()
        BoostMath.SAFETY_LIMITS.forEach { limit ->
            val chip = TextView(ctx).apply {
                text = ctx.getString(R.string.percent_fmt, limit)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                includeFontPadding = false
                gravity = Gravity.CENTER
                setPadding(dp(9), dp(5), dp(9), dp(5))
                minimumHeight = dp(28)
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

        // ---- Slider row: sleek circular [-]  [===o===]  [+] (no giant polka-dot ticks) ----
        val sliderRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val minus = TextView(ctx).apply {
            text = "−"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTextColor(onSurface)
            background = circleBg(variantBg, strokeColor = null, strokeDp = 0f)
            contentDescription = ctx.getString(R.string.cd_boost_down)
            setOnClickListener { BoostController.step(-BoostService.STEP_NOTIF) }
        }
        val slider = Slider(ctx).apply {
            valueFrom = 0f; stepSize = 1f
            isTickVisible = false
            trackHeight = dp(6)
            thumbRadius = dp(10)
            haloRadius = dp(14)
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
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTextColor(onSurface)
            background = circleBg(variantBg, strokeColor = null, strokeDp = 0f)
            contentDescription = ctx.getString(R.string.cd_boost_up)
            setOnClickListener { BoostController.step(+BoostService.STEP_NOTIF) }
        }
        sliderRow.addView(minus, LinearLayout.LayoutParams(dp(34), dp(34)))
        sliderRow.addView(slider, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        sliderRow.addView(plus, LinearLayout.LayoutParams(dp(34), dp(34)))
        root.addView(sliderRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        // ---- Bottom Action Row: Preset | Reset | Exit (soft tonal pills) ----
        val actionRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val presetBtn = makeActionPill(
            "",
            ctx.color(com.google.android.material.R.attr.colorSecondaryContainer),
            ctx.color(com.google.android.material.R.attr.colorOnSecondaryContainer)
        ) { BoostController.nextPreset() }
        val resetBtn = makeActionPill(
            ctx.getString(R.string.btn_reset_short),
            variantBg,
            onSurface
        ) { BoostController.resetToNormal() }
        val exitBtn = makeActionPill(
            ctx.getString(R.string.btn_exit_short),
            ctx.color(com.google.android.material.R.attr.colorErrorContainer),
            ctx.color(com.google.android.material.R.attr.colorOnErrorContainer)
        ) { BoostController.exitApp() }

        actionRow.addView(presetBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f))
        actionRow.addView(resetBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        actionRow.addView(exitBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        root.addView(actionRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        val metrics = ctx.resources.displayMetrics
        val width = dp(292).coerceAtMost(metrics.widthPixels - dp(16))
        val lp = WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            val b = bubbleParams
            x = ((b?.x ?: 0) - width / 2).coerceIn(dp(8), metrics.widthPixels - width - dp(8))
            y = ((b?.y ?: 0) + dp(50)).coerceAtMost(metrics.heightPixels - dp(260)).coerceAtLeast(dp(24))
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
        // Re-theme instantly if user changed theme, accent color, AMOLED, or language
        if (themeSignature() != activeThemeKey && bubble != null) {
            val wasOpen = panel != null
            hide()
            show()
            if (wasOpen) showPanel()
            return
        }
        val c = ctx
        val s = BoostController.current
        val primary = c.color(com.google.android.material.R.attr.colorPrimary)
        val onPrimary = c.color(com.google.android.material.R.attr.colorOnPrimary)
        val outlineVariant = c.color(com.google.android.material.R.attr.colorOutlineVariant)
        val cardBg = c.color(com.google.android.material.R.attr.colorSurfaceContainer)
        val variantBg = c.color(com.google.android.material.R.attr.colorSurfaceVariant)
        val onVariant = c.color(com.google.android.material.R.attr.colorOnSurfaceVariant)

        bubble?.apply {
            text = if (s.enabled) c.getString(R.string.percent_fmt, s.boostPercent) else c.getString(R.string.state_off_short)
            contentDescription = c.getString(R.string.cd_bubble_state,
                if (s.enabled) c.getString(R.string.percent_fmt, s.boostPercent) else c.getString(R.string.state_off))
            setTextColor(c.color(com.google.android.material.R.attr.colorOnSurface))
            background = circleBg(cardBg, if (s.enabled) primary else outlineVariant)
        }
        panelStatusDot?.background = circleBg(
            if (s.enabled) primary else outlineVariant,
            strokeColor = null,
            strokeDp = 0f
        )
        updating = true
        panelSwitch?.setSilently(s.enabled)
        panelSlider?.let { sl ->
            sl.valueTo = s.safetyLimit.toFloat()
            if (!sl.isPressed) sl.value = s.boostPercent.coerceIn(0, s.safetyLimit).toFloat()
            sl.isEnabled = s.enabled
        }
        panelMinus?.isEnabled = s.enabled
        panelPlus?.isEnabled = s.enabled
        panelValue?.text = c.getString(R.string.percent_fmt, s.boostPercent)
        panelPreset?.text = Lang.presetName(c, BoostController.activePreset.value)

        panelLimitButtons.forEach { (limit, chip) ->
            val selected = s.safetyLimit == limit
            chip.background = pillBg(if (selected) primary else variantBg, strokeColor = null, radiusDp = 10)
            chip.setTextColor(if (selected) onPrimary else onVariant)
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
