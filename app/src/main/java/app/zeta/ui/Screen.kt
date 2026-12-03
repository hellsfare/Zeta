package app.zeta.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import app.zeta.core.Observable
import app.zeta.core.Prefs
import app.zeta.ui.kit.dp

/** A page of the app. Subscriptions made with [bind]/[onPrefs] are released automatically in [destroy]. */
abstract class Screen(val host: MainActivity) {
    val ctx: Context get() = host
    abstract val title: String
    open val subtitle: String? = null
    open val actionIcon: Int? = null
    open fun onAction() {}

    lateinit var view: View
        private set
    private val subs = ArrayList<() -> Unit>()
    private val handler = Handler(Looper.getMainLooper())
    private var ticking: (() -> Unit)? = null
    private var resumed = false

    protected abstract fun create(): View

    fun build(): View { view = create(); return view }

    fun <T> bind(o: Observable<T>, f: (T) -> Unit) { subs += o.observe(f) }

    fun onPrefs(f: (String) -> Unit) {
        subs += Prefs.addListener { k -> Observable.main.post { if (subs.isNotEmpty()) f(k) } }
    }

    /** Runs [f] every second while the screen is resumed (elapsed timers). */
    fun everySecond(f: () -> Unit) {
        ticking = f
        if (resumed) loop()
    }

    private val tick = Runnable { loop() }
    private fun loop() {
        val f = ticking ?: return
        f()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 1000)
    }

    open fun onResume() { resumed = true; if (ticking != null) loop() }
    open fun onPause() { resumed = false; handler.removeCallbacks(tick) }

    fun destroy() {
        onPause()
        subs.forEach { it() }
        subs.clear()
        onDestroy()
    }

    open fun onDestroy() {}

    /** Standard scrollable page body. */
    fun scrollPage(content: LinearLayout): ScrollView = ScrollView(ctx).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        content.setPadding(ctx.dp(16), ctx.dp(4), ctx.dp(16), ctx.dp(24))
        addView(content)
    }
}
