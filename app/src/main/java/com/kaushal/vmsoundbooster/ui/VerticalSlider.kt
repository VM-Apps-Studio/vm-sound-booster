package com.kaushal.vmsoundbooster.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.roundToInt

/**
 * Vertical slider for one equalizer band (min..max millibels, centre = 0 dB). Supports touch, D-pad/keyboard
 * and TalkBack (range info + scroll actions). Step = 50 mB (0.5 dB).
 */
class VerticalSlider(context: Context) : View(context) {
    var min = -1500; var max = 1500
    var step = 50
    var value = 0
        private set
    var onChange: ((Int, Boolean) -> Unit)? = null
    var onStopTracking: (() -> Unit)? = null
    var label: String = ""

    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG)
    private val focusRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    init {
        isFocusable = true
        isClickable = true
        minimumWidth = context.dp(40)
        track.color = context.color(com.google.android.material.R.attr.colorSurfaceVariant)
        fill.color = context.color(com.google.android.material.R.attr.colorPrimary)
        thumb.color = context.color(com.google.android.material.R.attr.colorPrimary)
        focusRing.color = context.color(com.google.android.material.R.attr.colorOnSurface)
        focusRing.strokeWidth = context.dp(2).toFloat()
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setLevel(v: Int, fromUser: Boolean = false) {
        val nv = v.coerceIn(min, max)
        if (nv == value && !fromUser) { invalidate(); return }
        val changed = nv != value
        value = nv
        invalidate()
        if (changed) {
            onChange?.invoke(value, fromUser)
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
        }
    }

    private val pad get() = context.dp(14).toFloat()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val top = pad; val bottom = height - pad
        val tw = context.dp(6).toFloat()
        canvas.drawRoundRect(cx - tw / 2, top, cx + tw / 2, bottom, tw, tw, track)
        val zeroY = yFor(0); val y = yFor(value)
        canvas.drawRoundRect(cx - tw / 2, minOf(zeroY, y), cx + tw / 2, maxOf(zeroY, y), tw, tw, fill)
        canvas.drawLine(cx - context.dp(10), zeroY, cx + context.dp(10), zeroY, track)
        val r = context.dp(11).toFloat()
        canvas.drawCircle(cx, y, r, thumb)
        if (isFocused) canvas.drawCircle(cx, y, r + context.dp(4), focusRing)
    }

    private fun yFor(v: Int): Float {
        val top = pad; val bottom = height - pad
        val f = (v - min).toFloat() / (max - min).coerceAtLeast(1)
        return bottom - f * (bottom - top)
    }

    private fun valueFor(y: Float): Int {
        val top = pad; val bottom = height - pad
        val f = ((bottom - y) / (bottom - top)).coerceIn(0f, 1f)
        val raw = min + f * (max - min)
        return ((raw / step).roundToInt() * step)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); setLevel(valueFor(e.y), true) }
            MotionEvent.ACTION_MOVE -> setLevel(valueFor(e.y), true)
            MotionEvent.ACTION_UP -> { performClick(); parent?.requestDisallowInterceptTouchEvent(false); onStopTracking?.invoke() }
            MotionEvent.ACTION_CANCEL -> { parent?.requestDisallowInterceptTouchEvent(false); onStopTracking?.invoke() }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> { setLevel(value + step, true); onStopTracking?.invoke(); true }
        KeyEvent.KEYCODE_DPAD_DOWN -> { setLevel(value - step, true); onStopTracking?.invoke(); true }
        else -> super.onKeyDown(keyCode, event)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect); invalidate()
    }

    override fun getAccessibilityClassName(): CharSequence = android.widget.SeekBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, min / 100f, max / 100f, value / 100f)
        info.contentDescription = label
        if (isEnabled) {
            if (value < max) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            if (value > min) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { setLevel(value + 100, true); onStopTracking?.invoke(); true }
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { setLevel(value - 100, true); onStopTracking?.invoke(); true }
        else -> super.performAccessibilityAction(action, arguments)
    }
}
