package app.zeta.ui.kit

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density
/** Thin divider/outline width: ~0.75dp, never less than one physical pixel (correct on ldpi..xxxhdpi). */
fun Context.hairline(): Int = maxOf(1, (0.75f * resources.displayMetrics.density).toInt())
fun View.dp(v: Int): Int = context.dp(v)

fun lp(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
fun LinearLayout.LayoutParams.margins(l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = apply { setMargins(l, t, r, b) }

fun rounded(color: Int, radius: Float, strokeColor: Int = 0, strokeW: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (strokeW > 0) setStroke(strokeW, strokeColor)
    }

fun Context.ripple(content: Drawable?, radius: Float = dpf(12f), color: Int = Pal.alpha(Pal.header, 0.10f)): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(color), content, rounded(0xFFFFFFFF.toInt(), radius))

fun Context.text(s: CharSequence, sizeSp: Float = 15f, color: Int = Pal.text, bold: Boolean = false, lines: Int = 0): TextView =
    TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        if (sizeSp >= 20f) letterSpacing = -0.02f
        if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
        includeFontPadding = true
    }

fun Context.icon(res: Int, color: Int = Pal.text, sizeDp: Int = 24): ImageView = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(color)
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    scaleType = ImageView.ScaleType.FIT_CENTER
}

fun View.circleClip() {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) { outline.setOval(0, 0, view.width, view.height) }
    }
    clipToOutline = true
}

fun View.roundClip(radiusPx: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, radiusPx) }
    }
    clipToOutline = true
}

/** Subtle press-scale feedback used on cards and buttons. */
fun View.pressFeedback() {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(Anim.d(90)).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(Anim.d(140)).start()
        }
        false
    }
}

fun Context.vbox(padH: Int = 0, padV: Int = 0): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
}

fun Context.hbox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

/** Rounded settings card. */
fun Context.card(padDp: Int = 16): LinearLayout = vbox(padDp, padDp).apply {
    background = rounded(Pal.surface, dpf(16f), Pal.stroke, hairline())
    layoutParams = lp().margins(0, 0, 0, dp(12))
}

fun Context.sectionLabel(s: String): TextView = text(s.uppercase(), 12f, Pal.muted, bold = true).apply {
    letterSpacing = 0.08f
    layoutParams = lp().margins(dp(4), dp(8), 0, dp(8))
}

fun Context.divider(): View = View(this).apply {
    setBackgroundColor(Pal.divider)
    layoutParams = lp(MATCH, 1).margins(0, dp(10), 0, dp(10))
}

/** Icon + title + subtitle + switch row. Tapping anywhere on the row toggles. */
class ToggleRow(ctx: Context, iconRes: Int?, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) : LinearLayout(ctx) {
    val switch = DiscordSwitch(ctx)
    val subtitleView: TextView?
    val titleView: TextView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ctx.dp(52)
        setPadding(0, ctx.dp(6), 0, ctx.dp(6))
        background = ctx.ripple(null)
        iconRes?.let { addView(ctx.iconBadge(it), LayoutParams(ctx.dp(36), ctx.dp(36)).margins(0, 0, ctx.dp(12), 0)) }
        val col = ctx.vbox()
        titleView = ctx.text(title, 15f, Pal.header, bold = true)
        col.addView(titleView)
        subtitleView = subtitle?.let { ctx.text(it, 13f, Pal.muted).also { t -> col.addView(t, lp().margins(0, ctx.dp(2), 0, 0)) } }
        addView(col, LayoutParams(0, WRAP, 1f))
        switch.setChecked(checked)
        switch.onChange = onChange
        addView(switch, LayoutParams(WRAP, WRAP).margins(ctx.dp(12), 0, 0, 0))
        setOnClickListener { if (switch.isEnabled) switch.performClick() }
    }

    fun setRowEnabled(e: Boolean) {
        switch.isEnabled = e
        isEnabled = e
        alpha = if (e) 1f else 0.5f
        switch.alpha = 1f
    }
}

fun Context.iconBadge(res: Int, tint: Int = Pal.header, bg: Int = Pal.surfaceHi): FrameLayout = FrameLayout(this).apply {
    background = rounded(bg, dpf(10f))
    addView(icon(res, tint, 20), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
}

/** Row that navigates somewhere (chevron-less, Discord style). */
fun Context.navRow(iconRes: Int, title: String, subtitle: String?, onClick: () -> Unit): LinearLayout = hbox().apply {
    minimumHeight = dp(52)
    setPadding(0, dp(6), 0, dp(6))
    background = ripple(null)
    addView(iconBadge(iconRes), LinearLayout.LayoutParams(dp(36), dp(36)).margins(0, 0, dp(12), 0))
    val col = vbox()
    col.addView(text(title, 15f, Pal.header, bold = true))
    subtitle?.let { col.addView(text(it, 13f, Pal.muted), lp().margins(0, dp(2), 0, 0)) }
    addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
    addView(icon(app.zeta.R.drawable.ic_open_in_new, Pal.muted, 18))
    setOnClickListener { onClick() }
}

enum class BtnStyle { PRIMARY, SECONDARY, DANGER, SUCCESS, GHOST }

fun Context.button(label: String, style: BtnStyle = BtnStyle.PRIMARY, iconRes: Int? = null, onClick: () -> Unit): LinearLayout = hbox().apply {
    gravity = Gravity.CENTER
    minimumHeight = dp(44)
    setPadding(dp(16), dp(10), dp(16), dp(10))
    val (bg, fg) = when (style) {
        BtnStyle.PRIMARY -> Pal.accent to Pal.onAccent
        BtnStyle.SECONDARY -> Pal.surfaceHi to Pal.header
        BtnStyle.DANGER -> Pal.red to Pal.white
        BtnStyle.SUCCESS -> Pal.accent to Pal.onAccent
        BtnStyle.GHOST -> Color.TRANSPARENT to Pal.text
    }
    background = ripple(rounded(bg, dpf(10f), if (style == BtnStyle.GHOST) Pal.divider else 0, if (style == BtnStyle.GHOST) dp(1) else 0), dpf(10f))
    iconRes?.let { addView(icon(it, fg, 18), LinearLayout.LayoutParams(dp(18), dp(18)).margins(0, 0, dp(8), 0)) }
    addView(text(label, 14f, fg, bold = true, lines = 1))
    isClickable = true
    contentDescription = label
    setOnClickListener { onClick() }
    pressFeedback()
}

/** Segmented control (pill group). Animated highlight, real selection callback. */
class Segmented(ctx: Context, private val options: List<String>, selected: Int, private val onSelect: (Int) -> Unit) : LinearLayout(ctx) {
    private val items = ArrayList<TextView>()
    var selectedIndex = selected
        private set

    init {
        orientation = HORIZONTAL
        background = rounded(Pal.input, ctx.dpf(12f))
        setPadding(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
        options.forEachIndexed { i, s ->
            val t = ctx.text(s, 14f, Pal.muted, bold = true, lines = 1).apply {
                gravity = Gravity.CENTER
                setPadding(ctx.dp(8), ctx.dp(9), ctx.dp(8), ctx.dp(9))
                setOnClickListener { select(i, true) }
                isClickable = true
            }
            items += t
            addView(t, LayoutParams(0, WRAP, 1f))
        }
        select(selected, false)
    }

    fun select(i: Int, user: Boolean) {
        selectedIndex = i
        items.forEachIndexed { idx, t ->
            val on = idx == i
            t.setTextColor(if (on) Pal.onAccent else Pal.muted)
            val bg = rounded(if (on) Pal.accent else Color.TRANSPARENT, context.dpf(9f))
            t.background = bg
            if (on && user && Anim.enabled) {
                t.scaleX = 0.94f; t.scaleY = 0.94f
                t.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }
        }
        if (user) onSelect(i)
    }
}

/** Horizontal chip row (single choice). */
class ChipGroup(ctx: Context, options: List<String>, selected: Int, onSelect: (Int) -> Unit) : HorizontalScrollView(ctx) {
    private val row = ctx.hbox()
    private val chips = ArrayList<TextView>()
    var selectedIndex = selected
        private set

    init {
        isHorizontalScrollBarEnabled = false
        addView(row)
        options.forEachIndexed { i, s ->
            val c = ctx.text(s, 13f, Pal.text, bold = true, lines = 1).apply {
                setPadding(ctx.dp(14), ctx.dp(8), ctx.dp(14), ctx.dp(8))
                isClickable = true
                setOnClickListener { set(i); onSelect(i) }
            }
            chips += c
            row.addView(c, LinearLayout.LayoutParams(WRAP, WRAP).margins(0, 0, ctx.dp(8), 0))
        }
        set(selected)
    }

    fun set(i: Int) {
        selectedIndex = i
        chips.forEachIndexed { idx, c ->
            val on = idx == i
            c.setTextColor(if (on) Pal.onAccent else Pal.text)
            c.background = context.ripple(rounded(if (on) Pal.accent else Pal.surfaceHi, context.dpf(18f)), context.dpf(18f))
        }
    }
}

fun Context.input(hint: String, value: String, multiline: Boolean = false, password: Boolean = false, maxLen: Int = 0): EditText =
    EditText(this).apply {
        setText(value)
        this.hint = hint
        setHintTextColor(Pal.faint)
        setTextColor(Pal.header)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        background = rounded(Pal.input, dpf(10f))
        setPadding(dp(14), dp(12), dp(14), dp(12))
        inputType = when {
            password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            multiline -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            else -> InputType.TYPE_CLASS_TEXT
        }
        if (!multiline) maxLines = 1 else { minLines = 2; maxLines = 4 }
        if (maxLen > 0) filters = arrayOf(android.text.InputFilter.LengthFilter(maxLen))
        layoutParams = lp().margins(0, 0, 0, dp(10))
    }

/** Small coloured status pill, e.g. "Подключено". */
fun Context.pill(textStr: String, color: Int): TextView = text(textStr, 12f, color, bold = true, lines = 1).apply {
    background = rounded(Pal.alpha(color, 0.16f), dpf(10f))
    setPadding(dp(10), dp(4), dp(10), dp(4))
}

fun TextView.setPill(textStr: String, color: Int) {
    text = textStr
    setTextColor(color)
    background = rounded(Pal.alpha(color, 0.16f), context.dpf(10f))
}

fun View.fadeIn(delay: Long = 0) {
    if (!Anim.enabled) { alpha = 1f; translationY = 0f; return }
    alpha = 0f; translationY = dp(12).toFloat()
    animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(260)
        .setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
}

/** Staggered entrance for the direct children of a container. */
fun ViewGroup.staggerChildren(step: Long = 35) {
    for (i in 0 until childCount) getChildAt(i).fadeIn(i * step)
}

fun View.colorTransition(from: Int, to: Int, apply: (Int) -> Unit) {
    if (!Anim.enabled) { apply(to); return }
    ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 200
        addUpdateListener { apply(DiscordSwitch.blend(from, to, it.animatedValue as Float)) }
        start()
    }
}

fun solid(color: Int) = ColorDrawable(color)

fun formatElapsed(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}
