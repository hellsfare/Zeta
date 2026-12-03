package app.zeta.ui.kit

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.zeta.R
import app.zeta.core.CustomRpc
import app.zeta.core.ImageLoader
import app.zeta.core.OnlineStatus
import app.zeta.gateway.ActivitySpec

/** Discord's presence indicator: a dot on desktop, a phone glyph on mobile, crescent / minus / ring for other statuses. */
class StatusIndicator(ctx: Context) : View(ctx) {
    var status: OnlineStatus = OnlineStatus.ONLINE
        set(v) { field = v; invalidate(); contentDescription = v.title }
    var mobile: Boolean = false
        set(v) { field = v; invalidate() }
    var ringColor: Int = Pal.surface
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val ring = h * 0.16f
        val cx = w / 2; val cy = h / 2
        if (mobile && status != OnlineStatus.INVISIBLE) {
            val pw = h * 0.66f
            p.color = ringColor
            r.set(cx - pw / 2 - ring, 0f, cx + pw / 2 + ring, h)
            c.drawRoundRect(r, ring * 2, ring * 2, p)
            p.color = status.color
            r.set(cx - pw / 2, ring, cx + pw / 2, h - ring)
            c.drawRoundRect(r, pw * 0.22f, pw * 0.22f, p)
            p.color = ringColor
            val sx = pw * 0.17f
            r.set(cx - pw / 2 + sx, ring + sx * 1.3f, cx + pw / 2 - sx, h - ring - sx * 2.6f)
            c.drawRect(r, p)
            return
        }
        val rad = h / 2
        p.color = ringColor
        c.drawCircle(cx, cy, rad, p)
        val inner = rad - ring
        p.color = status.color
        c.drawCircle(cx, cy, inner, p)
        p.color = ringColor
        when (status) {
            OnlineStatus.IDLE -> c.drawCircle(cx - inner * 0.45f, cy - inner * 0.45f, inner * 0.62f, p)
            OnlineStatus.DND -> { r.set(cx - inner * 0.6f, cy - inner * 0.17f, cx + inner * 0.6f, cy + inner * 0.17f); c.drawRoundRect(r, inner, inner, p) }
            OnlineStatus.INVISIBLE -> c.drawCircle(cx, cy, inner * 0.45f, p)
            else -> Unit
        }
    }
}

/** Card that renders an activity the way Discord shows it in a user profile. */
class ActivityCardView(ctx: Context) : LinearLayout(ctx) {
    private val header = ctx.text("", 12f, Pal.muted, bold = true, lines = 1)
    private val large = ImageView(ctx)
    private val largeBox = FrameLayout(ctx)
    private val small = AvatarView(ctx).apply { ringColor = Pal.surface; ringWidth = ctx.dpf(2.5f) }
    private val placeholder = ctx.icon(R.drawable.ic_sports_esports, Pal.muted, 32)
    private val name = ctx.text("", 15f, Pal.header, bold = true, lines = 1)
    private val details = ctx.text("", 13f, Pal.text, lines = 1)
    private val state = ctx.text("", 13f, Pal.text, lines = 1)
    private val elapsed = ctx.text("", 13f, Pal.muted, lines = 1)
    private val buttons = ctx.vbox()
    private var startMs: Long? = null

    init {
        orientation = VERTICAL
        addView(header, lp().margins(0, 0, 0, ctx.dp(8)))
        val row = ctx.hbox().apply { gravity = Gravity.TOP }
        largeBox.background = rounded(Pal.surfaceHi, ctx.dpf(10f))
        largeBox.addView(placeholder, FrameLayout.LayoutParams(ctx.dp(32), ctx.dp(32), Gravity.CENTER))
        large.scaleType = ImageView.ScaleType.CENTER_CROP
        largeBox.addView(large, FrameLayout.LayoutParams(MATCH, MATCH))
        large.roundClip(ctx.dpf(10f))
        val outer = FrameLayout(ctx)
        outer.addView(largeBox, FrameLayout.LayoutParams(ctx.dp(72), ctx.dp(72)))
        // The badge sits inside the 78dp box (no negative margins), so no parent can clip it.
        outer.addView(small, FrameLayout.LayoutParams(ctx.dp(30), ctx.dp(30), Gravity.BOTTOM or Gravity.END))
        row.addView(outer, LayoutParams(ctx.dp(78), ctx.dp(78)))
        val col = ctx.vbox().apply { setPadding(ctx.dp(12), 0, 0, 0) }
        col.addView(name); col.addView(details); col.addView(state); col.addView(elapsed)
        row.addView(col, LayoutParams(0, WRAP, 1f))
        addView(row)
        addView(buttons, lp().margins(0, ctx.dp(10), 0, 0))
    }

    fun bind(a: ActivitySpec) {
        header.text = CustomRpc.typeHeader(a.type)
        name.text = a.name
        details.text = a.details.orEmpty(); details.visibility = if (a.details.isNullOrBlank()) GONE else VISIBLE
        state.text = a.state.orEmpty(); state.visibility = if (a.state.isNullOrBlank()) GONE else VISIBLE
        startMs = a.startMs
        tick()
        val px = context.dp(72)
        when {
            a.localPackage != null -> { placeholder.visibility = GONE; ImageLoader.loadAppIcon(large, a.localPackage, px) }
            a.localLargeUrl != null -> { placeholder.visibility = VISIBLE; ImageLoader.loadUrl(large, a.localLargeUrl, px) }
            else -> { large.setImageDrawable(null); large.tag = null; placeholder.visibility = VISIBLE }
        }
        if (a.localSmallUrl != null) {
            small.visibility = VISIBLE; small.setBitmap(null)
            ImageLoader.load(small, a.localSmallUrl, context.dp(30)) { bmp -> if (bmp != null) small.setBitmap(bmp) else small.visibility = GONE }
        } else { small.visibility = GONE; small.tag = null }
        buttons.removeAllViews()
        a.buttons.forEach { b ->
            buttons.addView(context.button(b.label, BtnStyle.SECONDARY) {
                try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(b.url))) } catch (_: Exception) {}
            }, lp().margins(0, 0, 0, context.dp(6)))
        }
    }

    /** Refreshes the "elapsed" line; call once per second while visible. */
    fun tick() {
        val s = startMs
        elapsed.visibility = if (s == null) GONE else VISIBLE
        if (s != null) elapsed.text = "${formatElapsed(System.currentTimeMillis() - s)} прошло"
    }
}

fun Context.emptyState(iconRes: Int, title: String, sub: String): LinearLayout = vbox().apply {
    gravity = Gravity.CENTER_HORIZONTAL
    setPadding(dp(8), dp(12), dp(8), dp(12))
    addView(iconBadge(iconRes, Pal.muted), LinearLayout.LayoutParams(dp(44), dp(44)).margins(0, 0, 0, dp(10)))
    addView(text(title, 15f, Pal.header, bold = true).apply { gravity = Gravity.CENTER })
    addView(text(sub, 13f, Pal.muted).apply { gravity = Gravity.CENTER }, lp().margins(0, dp(4), 0, 0))
}

fun TextView.gone(g: Boolean) { visibility = if (g) View.GONE else View.VISIBLE }
