package com.pureguard.app

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

object Theme {
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2

    fun mode(c: Context): Int = Prefs.sp(c).getInt("theme_mode", SYSTEM)
    fun setMode(c: Context, m: Int) = Prefs.sp(c).edit().putInt("theme_mode", m).apply()

    fun isDark(c: Context): Boolean = when (mode(c)) {
        LIGHT -> false
        DARK -> true
        else -> (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    class Palette(
        val bg: Int,
        val card: Int,
        val border: Int,
        val soft: Int,
        val accent: Int,
        val accentSoft: Int,
        val onAccent: Int,
        val good: Int,
        val bad: Int,
        val warn: Int,
        val text: Int,
        val muted: Int,
        val navBg: Int,
        val ringTrack: Int
    )

    private val lightPalette = Palette(
        bg = Color.parseColor("#F4F6F9"),
        card = Color.parseColor("#FFFFFF"),
        border = Color.parseColor("#E5E7EB"),
        soft = Color.parseColor("#EEF2F6"),
        accent = Color.parseColor("#0A84FF"),
        accentSoft = Color.parseColor("#E8F2FF"),
        onAccent = Color.parseColor("#FFFFFF"),
        good = Color.parseColor("#16A34A"),
        bad = Color.parseColor("#DC2626"),
        warn = Color.parseColor("#D97706"),
        text = Color.parseColor("#111827"),
        muted = Color.parseColor("#6B7280"),
        navBg = Color.parseColor("#FFFFFF"),
        ringTrack = Color.parseColor("#E5E7EB")
    )

    private val darkPalette = Palette(
        bg = Color.parseColor("#0B0F17"),
        card = Color.parseColor("#151C28"),
        border = Color.parseColor("#232E42"),
        soft = Color.parseColor("#1D2738"),
        accent = Color.parseColor("#38BDF8"),
        accentSoft = Color.parseColor("#162B40"),
        onAccent = Color.parseColor("#07101C"),
        good = Color.parseColor("#4ADE80"),
        bad = Color.parseColor("#F87171"),
        warn = Color.parseColor("#FBBF24"),
        text = Color.parseColor("#F1F5F9"),
        muted = Color.parseColor("#94A3B8"),
        navBg = Color.parseColor("#111824"),
        ringTrack = Color.parseColor("#232E42")
    )

    fun palette(c: Context): Palette = if (isDark(c)) darkPalette else lightPalette
}

class ProgressRingView(
    context: Context,
    private var progress: Float,
    private val trackColor: Int,
    private val progressColor: Int,
    private val strokePx: Float
) : View(context) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = trackColor
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
    }
    private val progPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = progressColor
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    fun setProgress(p: Float) {
        progress = p.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = strokePx / 2f + 2f
        rect.set(pad, pad, width - pad, height - pad)
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        if (progress > 0f) {
            canvas.drawArc(rect, -90f, 360f * progress, false, progPaint)
        }
    }
}

fun MainActivity.dp(x: Int) = (x * resources.displayMetrics.density).toInt()

fun MainActivity.shape(color: Int, r: Int, strokeColor: Int = 0, strokeDp: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(r).toFloat()
    if (strokeDp > 0 && strokeColor != 0) setStroke(dp(strokeDp), strokeColor)
}

fun MainActivity.lp(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
fun MainActivity.half(top: Int = 0) = LinearLayout.LayoutParams(0, dp(42), 1f).apply { topMargin = dp(top); marginEnd = dp(6) }

fun MainActivity.label(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
    text = t
    textSize = size
    setTextColor(color)
    if (bold) setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    else setTypeface(Typeface.create("sans-serif", Typeface.NORMAL))
}

fun MainActivity.button(t: String, filled: Boolean, onClick: () -> Unit) = Button(this).apply {
    val p = Theme.palette(this@button)
    text = t
    isAllCaps = false
    textSize = 14f
    minHeight = 0
    minimumHeight = 0
    setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    setTextColor(if (filled) p.onAccent else p.accent)
    background = shape(if (filled) p.accent else p.soft, 12)
    setPadding(dp(14), dp(9), dp(14), dp(9))
    setOnClickListener { onClick() }
}

fun MainActivity.pill(t: String, active: Boolean, onClick: () -> Unit) = TextView(this).apply {
    val p = Theme.palette(this@pill)
    text = t
    textSize = 13f
    gravity = Gravity.CENTER
    setTypeface(Typeface.create("sans-serif-medium", if (active) Typeface.BOLD else Typeface.NORMAL))
    setTextColor(if (active) p.onAccent else p.muted)
    background = shape(if (active) p.accent else p.soft, 20)
    setPadding(dp(14), dp(8), dp(14), dp(8))
    setOnClickListener { onClick() }
}

fun MainActivity.segmentedBar(items: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout {
    val p = Theme.palette(this)
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = shape(p.soft, 14)
        setPadding(dp(4), dp(4), dp(4), dp(4))
    }
    items.forEachIndexed { idx, title ->
        val active = idx == selected
        val tv = TextView(this).apply {
            text = title
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTypeface(Typeface.create("sans-serif-medium", if (active) Typeface.BOLD else Typeface.NORMAL))
            setTextColor(if (active) p.text else p.muted)
            background = if (active) shape(p.card, 10, p.border, 1) else null
            setPadding(dp(6), dp(8), dp(6), dp(8))
            setOnClickListener { onSelect(idx) }
        }
        bar.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
    }
    return bar
}

fun MainActivity.check(t: String, on: Boolean, onChange: (Boolean) -> Unit) = CheckBox(this).apply {
    val p = Theme.palette(this@check)
    text = t
    textSize = 14f
    setTextColor(p.text)
    isChecked = on
    buttonTintList = ColorStateList.valueOf(p.accent)
    setPadding(dp(4), dp(6), dp(4), dp(6))
    setOnCheckedChangeListener { _, v -> onChange(v) }
}

fun MainActivity.edit(hint: String, password: Boolean = false) = EditText(this).apply {
    val p = Theme.palette(this@edit)
    this.hint = hint
    setHintTextColor(p.muted)
    setTextColor(p.text)
    textSize = 15f
    if (password) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    background = shape(p.soft, 12, p.border, 1)
    setPadding(dp(14), dp(11), dp(14), dp(11))
}

fun MainActivity.card(parent: LinearLayout, title: String? = null, sub: String? = null): LinearLayout {
    val p = Theme.palette(this)
    val c = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(p.card, 18, p.border, 1)
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }
    if (title != null) c.addView(label(title, 16f, p.text, true))
    if (sub != null) c.addView(label(sub, 12.5f, p.muted).apply { setPadding(0, dp(3), 0, dp(8)) })
    parent.addView(c, lp().apply { bottomMargin = dp(12) })
    return c
}

fun MainActivity.header(root: LinearLayout, title: String, subtitle: String? = null) {
    val p = Theme.palette(this)
    root.addView(label(title, 26f, p.text, true).apply {
        setPadding(0, 0, 0, if (subtitle == null) dp(14) else dp(2))
    })
    if (subtitle != null) {
        root.addView(label(subtitle, 13.5f, p.muted).apply { setPadding(0, 0, 0, dp(14)) })
    }
}

fun MainActivity.divider(parent: LinearLayout, topDp: Int = 8, bottomDp: Int = 8) {
    val p = Theme.palette(this)
    parent.addView(View(this).apply { setBackgroundColor(p.border) }, LinearLayout.LayoutParams(-1, dp(1)).apply {
        topMargin = dp(topDp)
        bottomMargin = dp(bottomDp)
    })
}

fun MainActivity.input(
    title: String,
    hint: String,
    multiline: Boolean = false,
    numeric: Boolean = false,
    decimal: Boolean = false,
    onOk: (String) -> Unit
) {
    val e = edit(hint)
    if (numeric) e.inputType = InputType.TYPE_CLASS_NUMBER
    if (decimal) e.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    if (multiline) {
        e.minLines = 4
        e.gravity = Gravity.TOP
    }
    val box = FrameLayout(this).apply { setPadding(dp(20), dp(10), dp(20), 0); addView(e) }
    AlertDialog.Builder(this).setTitle(title).setView(box)
        .setPositiveButton("Save") { _, _ -> val t = e.text.toString().trim(); if (t.isNotEmpty()) onOk(t) }
        .setNegativeButton("Cancel", null).show()
}
