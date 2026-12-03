package app.zeta.ui.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View

/**
 * Circular avatar drawn entirely by this view (BitmapShader), so the circle never depends on
 * outline clipping or on the parent's clip bounds. Replaces the old ImageView + clipToOutline
 * avatar whose top half was cut off by the hero row (see HomeScreen).
 *
 * Draw order: outer ring ([ringColor], [ringWidth]) → inner disc (bitmap centre-cropped, or
 * [placeholderBg] with a tinted [placeholder] icon).
 */
class AvatarView(ctx: Context) : View(ctx) {
    var ringColor: Int = Pal.surface
        set(v) { field = v; invalidate() }
    var ringWidth: Float = ctx.dpf(5f)
        set(v) { field = v; invalidate() }
    var placeholderBg: Int = Pal.surfaceHi
    var placeholderTint: Int = Pal.muted
    private var placeholder: Drawable? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shaderMatrix = Matrix()
    private var bitmap: Bitmap? = null
    private var shader: BitmapShader? = null

    fun setBitmap(b: Bitmap?) {
        bitmap = b
        shader = b?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        updateMatrix(); invalidate()
    }

    fun setPlaceholder(res: Int) {
        placeholder = context.getDrawable(res)?.mutate()?.apply { setTint(placeholderTint) }
        setBitmap(null)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { updateMatrix() }

    private fun updateMatrix() {
        val b = bitmap ?: return
        val s = shader ?: return
        val d = minOf(width, height) - 2 * ringWidth
        if (d <= 0f) return
        // centre-crop into the inner disc
        val scale = d / minOf(b.width, b.height).toFloat()
        val dx = (width - b.width * scale) / 2f
        val dy = (height - b.height * scale) / 2f
        shaderMatrix.setScale(scale, scale); shaderMatrix.postTranslate(dx, dy)
        s.setLocalMatrix(shaderMatrix)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(width, height) / 2f
        if (r <= 0f) return
        paint.shader = null
        if (ringWidth > 0f) { paint.color = ringColor; c.drawCircle(cx, cy, r, paint) }
        val inner = r - ringWidth
        val s = shader
        if (s != null) {
            paint.shader = s; c.drawCircle(cx, cy, inner, paint); paint.shader = null
        } else {
            paint.color = placeholderBg; c.drawCircle(cx, cy, inner, paint)
            placeholder?.let {
                val half = (inner * 0.55f).toInt()
                it.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
                it.draw(c)
            }
        }
    }
}
