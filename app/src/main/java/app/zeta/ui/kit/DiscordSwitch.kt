package app.zeta.ui.kit

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.Checkable

/** Animated Discord-style toggle: grey track with an "x", green track with a check mark. */
class DiscordSwitch(ctx: Context) : View(ctx), Checkable {
    private var checked = false
    private var progress = 0f
    private var anim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    var onChange: ((Boolean) -> Unit)? = null

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Переключатель"
        setOnClickListener { setChecked(!checked, animate = true, fromUser = true) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(dp(46), dp(28))
    }

    override fun isChecked() = checked
    override fun toggle() = setChecked(!checked)
    override fun setChecked(c: Boolean) = setChecked(c, animate = false, fromUser = false)

    fun setChecked(c: Boolean, animate: Boolean, fromUser: Boolean = false) {
        if (c == checked && (anim == null || !anim!!.isRunning)) { progress = if (c) 1f else 0f; invalidate(); return }
        checked = c
        anim?.cancel()
        val target = if (c) 1f else 0f
        if (animate && Anim.enabled && isAttachedToWindow) {
            anim = ValueAnimator.ofFloat(progress, target).apply {
                duration = 180
                interpolator = DecelerateInterpolator()
                addUpdateListener { progress = it.animatedValue as Float; invalidate() }
                start()
            }
        } else { progress = target; invalidate() }
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
        if (fromUser) onChange?.invoke(c)
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.4f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val pad = dp(2).toFloat()
        paint.color = blend(Pal.switchOff, Pal.accent, progress)
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, h / 2, h / 2, paint)
        val r = h / 2 - pad
        val cx = pad + r + (w - 2 * pad - 2 * r) * progress
        val cy = h / 2
        paint.color = if (Pal.dark) blend(0xFFBDBDBD.toInt(), 0xFF000000.toInt(), progress) else 0xFFFFFFFF.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        glyph.color = paint.run { blend(Pal.switchOff, Pal.accent, progress) }
        glyph.strokeWidth = dp(2).toFloat()
        val s = r * 0.42f
        if (progress < 0.5f) {
            glyph.alpha = ((1 - progress * 2) * 255).toInt()
            canvas.drawLine(cx - s, cy - s, cx + s, cy + s, glyph)
            canvas.drawLine(cx - s, cy + s, cx + s, cy - s, glyph)
        } else {
            glyph.alpha = ((progress - 0.5f) * 2 * 255).toInt()
            canvas.drawLine(cx - s, cy, cx - s * 0.2f, cy + s * 0.8f, glyph)
            canvas.drawLine(cx - s * 0.2f, cy + s * 0.8f, cx + s, cy - s * 0.7f, glyph)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = checked
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        fun blend(a: Int, b: Int, t: Float): Int {
            val ia = 1 - t
            val ar = (a shr 16 and 0xFF); val ag = (a shr 8 and 0xFF); val ab = (a and 0xFF)
            val br = (b shr 16 and 0xFF); val bg = (b shr 8 and 0xFF); val bb = (b and 0xFF)
            return (0xFF shl 24) or ((ar * ia + br * t).toInt() shl 16) or ((ag * ia + bg * t).toInt() shl 8) or (ab * ia + bb * t).toInt()
        }
    }
}
