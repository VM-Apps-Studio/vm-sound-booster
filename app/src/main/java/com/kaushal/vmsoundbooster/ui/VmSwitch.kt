package com.kaushal.vmsoundbooster.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import com.kaushal.vmsoundbooster.R

/**
 * Slim borderless pill toggle switch (44dp x 24dp track, 18dp circular thumb, ZERO OFF outline).
 */
class VmSwitch(context: Context, initialChecked: Boolean = false) : FrameLayout(context) {
    private val trackW = context.dp(44)
    private val trackH = context.dp(24)
    private val thumbSize = context.dp(18)
    private val pad = context.dp(3)
    private val maxOffset = (trackW - thumbSize - pad * 2).toFloat()

    private val trackDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = (trackH / 2f)
    }
    private val thumbView = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
        }
    }

    private var _checked = initialChecked
    private var listener: ((Boolean) -> Unit)? = null
    private var animator: ValueAnimator? = null

    var isChecked: Boolean
        get() = _checked
        set(value) { setCheckedInternal(value, notify = false, animate = true) }

    init {
        minimumWidth = trackW
        minimumHeight = trackH
        background = trackDrawable
        val tlp = LayoutParams(thumbSize, thumbSize, Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = pad
        }
        addView(thumbView, tlp)
        applyVisuals(if (_checked) 1f else 0f)
        setOnClickListener {
            setCheckedInternal(!_checked, notify = true, animate = true)
        }
    }

    fun setOnCheckedChangeListener(l: (Boolean) -> Unit) {
        listener = l
    }

    fun setSilently(value: Boolean) {
        if (_checked == value) return
        setCheckedInternal(value, notify = false, animate = false)
    }

    private fun setCheckedInternal(value: Boolean, notify: Boolean, animate: Boolean) {
        val changed = _checked != value
        _checked = value
        val target = if (value) 1f else 0f
        animator?.cancel()
        if (animate && isAttachedToWindow) {
            val start = if (maxOffset > 0f) (thumbView.translationX / maxOffset).coerceIn(0f, 1f) else 0f
            animator = ValueAnimator.ofFloat(start, target).apply {
                duration = 140L
                interpolator = DecelerateInterpolator()
                addUpdateListener { applyVisuals(it.animatedValue as Float) }
                start()
            }
        } else {
            applyVisuals(target)
        }
        if (notify && changed) listener?.invoke(value)
    }

    private fun applyVisuals(fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        thumbView.translationX = maxOffset * f
        val offTrack = context.color(com.google.android.material.R.attr.colorSurfaceVariant)
        val onTrack = context.color(com.google.android.material.R.attr.colorPrimary)
        val offThumb = context.color(com.google.android.material.R.attr.colorOnSurfaceVariant)
        val onThumb = context.color(com.google.android.material.R.attr.colorOnPrimary)
        trackDrawable.setColor(blendColors(offTrack, onTrack, f))
        (thumbView.background as? GradientDrawable)?.setColor(blendColors(offThumb, onThumb, f))
    }

    private fun blendColors(c1: Int, c2: Int, t: Float): Int {
        val inv = 1f - t
        return Color.argb(
            (Color.alpha(c1) * inv + Color.alpha(c2) * t).toInt(),
            (Color.red(c1) * inv + Color.red(c2) * t).toInt(),
            (Color.green(c1) * inv + Color.green(c2) * t).toInt(),
            (Color.blue(c1) * inv + Color.blue(c2) * t).toInt()
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(trackW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(trackH, MeasureSpec.EXACTLY)
        )
    }
}

/**
 * Full row wrapper matching UI Engine v2.0: compact label on left, slim 44x24dp VmSwitch on right.
 */
class VmSwitchRow(
    context: Context,
    label: CharSequence,
    initialChecked: Boolean,
    onChange: (Boolean) -> Unit
) : LinearLayout(context) {
    val toggle = VmSwitch(context, initialChecked).apply {
        setOnCheckedChangeListener(onChange)
    }
    private val labelView: TextView? = if (label.isNotEmpty()) {
        TextView(context).apply {
            text = label
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_VMSB_Body)
            setTextColor(context.color(com.google.android.material.R.attr.colorOnSurface))
        }
    } else null

    var isChecked: Boolean
        get() = toggle.isChecked
        set(value) { toggle.isChecked = value }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(42)
        if (labelView != null) {
            addView(labelView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = context.dp(12) })
            setOnClickListener { toggle.performClick() }
        }
        addView(toggle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun setSilently(v: Boolean) = toggle.setSilently(v)
}
