package com.kaushal.vmsoundbooster.ui

import android.content.Context
import android.content.res.ColorStateList
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.kaushal.vmsoundbooster.R
import kotlinx.coroutines.launch

/** Small view toolkit so every screen uses the same tokens (8dp grid, rounded cards, one accent). */
fun Context.dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
fun Context.color(@AttrRes attr: Int): Int = MaterialColors.getColor(this, attr, 0)

val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun lp(w: Int = MATCH, h: Int = WRAP, top: Int = 0, bottom: Int = 0, weight: Float = 0f) =
    LinearLayout.LayoutParams(w, h, weight).apply { topMargin = top; bottomMargin = bottom }

/** Ignores a second tap within 700 ms (blocks double taps on every action). */
fun View.onClickOnce(block: (View) -> Unit) {
    var last = 0L
    setOnClickListener { v ->
        val now = SystemClock.elapsedRealtime()
        if (now - last > 700) { last = now; block(v) }
    }
}

fun Context.column(padH: Int = 0, padV: Int = 0): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
}

fun Context.row(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun Context.text(s: CharSequence, style: Int = R.style.TextAppearance_VMSB_Body, @AttrRes colorAttr: Int = com.google.android.material.R.attr.colorOnSurface): TextView =
    TextView(this).apply {
        text = s
        TextViewCompat.setTextAppearance(this, style)
        setTextColor(color(colorAttr))
    }

fun Context.title(s: CharSequence) = text(s, R.style.TextAppearance_VMSB_Title)
fun Context.headline(s: CharSequence) = text(s, R.style.TextAppearance_VMSB_Headline)
fun Context.caption(s: CharSequence) = text(s, R.style.TextAppearance_VMSB_Caption, com.google.android.material.R.attr.colorOnSurfaceVariant)

fun Context.card(): Pair<MaterialCardView, LinearLayout> {
    val inner = column(16, 16)
    val c = MaterialCardView(this).apply {
        radius = dp(20).toFloat()
        cardElevation = 0f
        strokeWidth = 0
        setCardBackgroundColor(color(com.google.android.material.R.attr.colorSurfaceContainer))
        addView(inner, FrameLayout.LayoutParams(MATCH, WRAP))
        layoutParams = lp(bottom = dp(12))
    }
    return c to inner
}

enum class BtnStyle { FILLED, TONAL, OUTLINED, TEXT }

fun Context.button(label: CharSequence, style: BtnStyle = BtnStyle.FILLED, @DrawableRes icon: Int = 0, onClick: (View) -> Unit): MaterialButton {
    val attr = when (style) {
        BtnStyle.FILLED -> com.google.android.material.R.attr.materialButtonStyle
        BtnStyle.TONAL -> com.google.android.material.R.attr.materialButtonStyle
        BtnStyle.OUTLINED -> com.google.android.material.R.attr.materialButtonStyle
        BtnStyle.TEXT -> com.google.android.material.R.attr.borderlessButtonStyle
    }
    return MaterialButton(this, null, attr).apply {
        text = label
        minHeight = dp(42); minimumHeight = dp(42)
        insetTop = 0; insetBottom = 0
        setPadding(dp(14), dp(8), dp(14), dp(8))
        isAllCaps = false
        maxLines = 1
        letterSpacing = 0f
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 11, 14, 1, TypedValue.COMPLEX_UNIT_SP)
        cornerRadius = dp(14)
        elevation = 0f
        stateListAnimator = null
        when (style) {
            BtnStyle.TONAL -> {
                backgroundTintList = ColorStateList.valueOf(color(com.google.android.material.R.attr.colorSecondaryContainer))
                setTextColor(color(com.google.android.material.R.attr.colorOnSecondaryContainer))
            }
            BtnStyle.OUTLINED -> {
                backgroundTintList = ColorStateList.valueOf(color(com.google.android.material.R.attr.colorSurfaceVariant))
                setTextColor(color(com.google.android.material.R.attr.colorOnSurface))
                strokeWidth = 0
            }
            else -> {}
        }
        if (icon != 0) {
            setIconResource(icon)
            iconSize = dp(18)
            iconPadding = dp(6)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
        }
        onClickOnce(onClick)
    }
}

fun Context.iconButton(@DrawableRes icon: Int, cd: String, debounce: Boolean = true, onClick: (View) -> Unit): MaterialButton =
    MaterialButton(this, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
        setIconResource(icon)
        contentDescription = cd
        minWidth = dp(48); minimumWidth = dp(48); minHeight = dp(48); minimumHeight = dp(48)
        iconTint = ColorStateList.valueOf(color(com.google.android.material.R.attr.colorOnSurface))
        if (debounce) onClickOnce(onClick) else setOnClickListener(onClick)
    }

fun MaterialSwitch.applySlimStyle() {
    val ctx = context
    val trackColors = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(ctx.color(com.google.android.material.R.attr.colorPrimary), ctx.color(com.google.android.material.R.attr.colorSurfaceVariant))
    )
    val thumbColors = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(ctx.color(com.google.android.material.R.attr.colorOnPrimary), ctx.color(com.google.android.material.R.attr.colorOnSurfaceVariant))
    )
    trackTintList = trackColors
    thumbTintList = thumbColors
    trackDecorationTintList = ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
    switchMinWidth = ctx.dp(44)
}

fun Context.switchRow(label: CharSequence, checked: Boolean, onChange: (Boolean) -> Unit): MaterialSwitch =
    MaterialSwitch(this).apply {
        text = label
        isChecked = checked
        minHeight = dp(44)
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_VMSB_Body)
        setTextColor(color(com.google.android.material.R.attr.colorOnSurface))
        applySlimStyle()
        setOnCheckedChangeListener { b, v -> if (b.getTag(R.id.tag_silent) != true) onChange(v) }
    }

/** Set a switch without firing its listener. */
fun MaterialSwitch.setSilently(v: Boolean) {
    if (isChecked == v) return
    setTag(R.id.tag_silent, true); isChecked = v; setTag(R.id.tag_silent, null)
}

fun Context.slider(from: Float, to: Float, step: Float, value: Float, cd: String): Slider = Slider(this).apply {
    valueFrom = from; valueTo = to; stepSize = step
    this.value = value.coerceIn(from, to)
    contentDescription = cd
    minimumHeight = dp(44)
    isTickVisible = false
    trackHeight = dp(6)
    thumbRadius = dp(10)
    haloRadius = dp(16)
}

fun Context.toggleGroup(labels: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout {
    val container = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(color(com.google.android.material.R.attr.colorSurfaceVariant))
        }
    }
    val activeBg = color(com.google.android.material.R.attr.colorPrimary)
    val activeFg = color(com.google.android.material.R.attr.colorOnPrimary)
    val inactiveFg = color(com.google.android.material.R.attr.colorOnSurfaceVariant)
    val pills = mutableListOf<TextView>()

    fun applySelected(idx: Int) {
        pills.forEachIndexed { i, tv ->
            val on = i == idx
            tv.background = if (on) android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(11).toFloat()
                setColor(activeBg)
            } else null
            tv.setTextColor(if (on) activeFg else inactiveFg)
            tv.typeface = if (on) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
            tv.isSelected = on
        }
        container.setTag(R.id.tag_silent, idx)
    }

    labels.forEachIndexed { i, l ->
        val tv = TextView(this).apply {
            text = l
            gravity = Gravity.CENTER
            maxLines = 1
            minHeight = dp(38)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            includeFontPadding = false
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
            setOnClickListener {
                val prev = container.getTag(R.id.tag_silent) as? Int ?: -1
                if (prev != i) {
                    applySelected(i)
                    onSelect(i)
                }
            }
        }
        pills += tv
        container.addView(tv, LinearLayout.LayoutParams(0, WRAP, 1f))
    }
    container.tag = pills
    applySelected(selected.coerceIn(0, (labels.size - 1).coerceAtLeast(0)))
    return container
}

@Suppress("UNCHECKED_CAST")
fun LinearLayout.selectIndex(i: Int) {
    val pills = tag as? List<TextView> ?: return
    val prev = getTag(R.id.tag_silent) as? Int ?: -1
    if (i !in pills.indices || prev == i) return
    val activeBg = context.color(com.google.android.material.R.attr.colorPrimary)
    val activeFg = context.color(com.google.android.material.R.attr.colorOnPrimary)
    val inactiveFg = context.color(com.google.android.material.R.attr.colorOnSurfaceVariant)
    pills.forEachIndexed { idx, tv ->
        val on = idx == i
        tv.background = if (on) android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = context.dp(11).toFloat()
            setColor(activeBg)
        } else null
        tv.setTextColor(if (on) activeFg else inactiveFg)
        tv.typeface = if (on) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        tv.isSelected = on
    }
    setTag(R.id.tag_silent, i)
}

fun Context.progress(): ProgressBar = ProgressBar(this).apply { isIndeterminate = true }

fun Context.confirm(title: String, message: String, positive: String, destructive: Boolean = false, onYes: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title).setMessage(message)
        .setPositiveButton(positive) { _, _ -> onYes() }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

fun Context.info(title: String, message: String) {
    MaterialAlertDialogBuilder(this).setTitle(title).setMessage(message).setPositiveButton(R.string.ok, null).show()
}

/** Text input dialog with validation; [validate] returns an error message or null. */
fun Context.inputDialog(title: String, hint: String, initial: String, number: Boolean = false,
                        validate: suspend (String) -> String?, onOk: (String) -> Unit, scope: kotlinx.coroutines.CoroutineScope) {
    val til = TextInputLayout(this).apply {
        this.hint = hint
        boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
        boxBackgroundColor = color(com.google.android.material.R.attr.colorSurfaceVariant)
        boxStrokeWidth = 0
        boxStrokeWidthFocused = 0
        setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
        setPadding(dp(16), dp(8), dp(16), 0)
    }
    val et = TextInputEditText(til.context).apply {
        setText(initial); setSingleLine()
        inputType = if (number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
    til.addView(et)
    val d = MaterialAlertDialogBuilder(this).setTitle(title).setView(til)
        .setPositiveButton(R.string.ok, null).setNegativeButton(R.string.cancel, null).create()
    d.setOnShowListener {
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).onClickOnce {
            val v = et.text?.toString().orEmpty()
            scope.launchMain {
                val err = validate(v)
                if (err != null) til.error = err else { d.dismiss(); onOk(v.trim()) }
            }
        }
    }
    d.show()
}

fun kotlinx.coroutines.CoroutineScope.launchMain(block: suspend () -> Unit) =
    launch(kotlinx.coroutines.Dispatchers.Main) { block() }

/** A status label that never relies on colour alone: it always carries a word (e.g. "Working", "Not available"). */
fun Context.statusChip(label: String, ok: Boolean?): TextView = text(label, R.style.TextAppearance_VMSB_Label).apply {
    setPadding(dp(10), dp(4), dp(10), dp(4))
    val bg = when (ok) {
        true -> com.google.android.material.R.attr.colorPrimaryContainer
        false -> com.google.android.material.R.attr.colorErrorContainer
        null -> com.google.android.material.R.attr.colorSurfaceVariant
    }
    val fg = when (ok) {
        true -> com.google.android.material.R.attr.colorOnPrimaryContainer
        false -> com.google.android.material.R.attr.colorOnErrorContainer
        null -> com.google.android.material.R.attr.colorOnSurfaceVariant
    }
    background = ContextCompat.getDrawable(context, R.drawable.bg_chip)?.mutate()?.apply { setTint(color(bg)) }
    setTextColor(color(fg))
}
