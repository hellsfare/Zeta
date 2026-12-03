package app.zeta.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import app.zeta.R
import app.zeta.core.Prefs
import app.zeta.ui.kit.hairline
import app.zeta.detect.AppCatalog
import app.zeta.ui.kit.Anim
import app.zeta.ui.kit.MATCH
import app.zeta.ui.kit.Pal
import app.zeta.ui.kit.WRAP
import app.zeta.ui.kit.dp
import app.zeta.ui.kit.dpf
import app.zeta.ui.kit.hbox
import app.zeta.ui.kit.icon
import app.zeta.ui.kit.margins
import app.zeta.ui.kit.ripple
import app.zeta.ui.kit.rounded
import app.zeta.ui.kit.text
import app.zeta.ui.kit.vbox
import app.zeta.ui.screens.AboutScreen
import app.zeta.ui.screens.ActivityScreen
import app.zeta.ui.screens.AppsScreen
import app.zeta.ui.screens.DeviceScreen
import app.zeta.ui.screens.HomeScreen
import app.zeta.ui.screens.SettingsScreen

/** Single-activity shell: bottom navigation on phones, navigation rail on wide screens (≥600dp). */
class MainActivity : Activity() {
    enum class Tab(val label: String, val icon: Int) {
        HOME("Home", R.drawable.ic_home),
        DEVICE("Device", R.drawable.ic_smartphone),
        ACTIVITY("Activity", R.drawable.ic_radar),
        APPS("Apps", R.drawable.ic_apps),
        SETTINGS("Settings", R.drawable.ic_settings),
        ABOUT("About", R.drawable.ic_info),
    }

    private lateinit var root: FrameLayout
    private lateinit var container: FrameLayout
    private lateinit var topBar: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var backBtn: ImageView
    private lateinit var actionBtn: ImageView
    private var bottomBar: LinearLayout? = null
    private var rail: LinearLayout? = null
    private val navViews = HashMap<Tab, Pair<View, ImageView>>()

    var tab = Tab.HOME
        private set
    private var base: Screen? = null
    private val stack = ArrayList<Screen>()
    private var resumed = false
    private var backCallback: Any? = null
    private var pendingAppsFilter: Int = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        // Replace the launch (splash) theme with the light or dark Zeta theme before any view exists.
        Pal.apply(this, Prefs.themeMode, Prefs.amoled)
        setTheme(if (Pal.dark) R.style.Theme_Zeta_Dark else R.style.Theme_Zeta)
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        else @Suppress("DEPRECATION") {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        tab = savedInstanceState?.getString("tab")?.let { t -> Tab.entries.firstOrNull { it.name == t } } ?: Tab.HOME
        intent?.getStringExtra("tab")?.let { t -> Tab.entries.firstOrNull { it.name == t }?.let { tab = it } }
        buildShell()
        applySystemBars()
        showTab(tab, animate = false, force = true)
        if (savedInstanceState == null) showIntro()
        AppCatalog.ensureLoaded(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        Auth.ensureServiceState(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tab.name)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.getStringExtra("tab")?.let { t -> Tab.entries.firstOrNull { it.name == t }?.let { showTab(it) } }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        base?.onResume(); stack.lastOrNull()?.onResume()
    }

    override fun onPause() {
        resumed = false
        base?.onPause(); stack.lastOrNull()?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        stack.forEach { it.destroy() }; stack.clear()
        base?.destroy(); base = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // System light/dark switch while "Как в системе" is selected → re-theme.
        val wasDark = Pal.dark
        Pal.apply(this, Prefs.themeMode, Prefs.amoled)
        if (wasDark != Pal.dark) { recreate(); return }
        val wasWide = rail != null
        if (wasWide != isWide()) {
            // Rebuild the shell for the new size class, keeping the current section.
            stack.forEach { it.destroy() }; stack.clear()
            base?.destroy(); base = null
            buildShell()
            showTab(tab, animate = false, force = true)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        base?.onResume()
    }

    /** Re-creates the UI (used after switching AMOLED theme). */
    fun rebuild() {
        stack.forEach { it.destroy() }; stack.clear()
        base?.destroy(); base = null
        buildShell()
        showTab(tab, animate = false, force = true)
    }

    private fun isWide() = resources.configuration.screenWidthDp >= 600

    // ------------------------------------------------------------------ shell

    private fun buildShell() {
        window.decorView.setBackgroundColor(Pal.bg)
        navViews.clear()
        root = FrameLayout(this).apply { setBackgroundColor(Pal.bg) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val column = vbox()

        topBar = hbox().apply { setPadding(dp(8), dp(10), dp(8), dp(6)); minimumHeight = dp(60) }
        backBtn = icon(R.drawable.ic_arrow_back, Pal.header).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8)); background = ripple(null, dpf(20f))
            contentDescription = "Назад"; visibility = View.GONE
            setOnClickListener { handleBack() }
        }
        topBar.addView(backBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
        val titles = vbox().apply { setPadding(dp(8), 0, 0, 0) }
        titleView = text("", 24f, Pal.header, bold = true, lines = 1)
        subtitleView = text("", 13f, Pal.muted, lines = 1)
        titles.addView(titleView); titles.addView(subtitleView)
        topBar.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        actionBtn = icon(R.drawable.ic_refresh, Pal.header).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8)); background = ripple(rounded(Pal.surface, dpf(20f)), dpf(20f))
            visibility = View.GONE
            setOnClickListener { (stack.lastOrNull() ?: base)?.onAction() }
        }
        topBar.addView(actionBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
        column.addView(topBar, LinearLayout.LayoutParams(MATCH, WRAP))

        container = FrameLayout(this)
        column.addView(container, LinearLayout.LayoutParams(MATCH, 0, 1f))

        if (isWide()) {
            bottomBar = null
            val r = vbox().apply {
                setBackgroundColor(Pal.nav); gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), dp(16), dp(8), dp(16))
            }
            r.addView(icon(R.drawable.ic_zeta_mark, Pal.accent, 32), LinearLayout.LayoutParams(dp(32), dp(32)).margins(0, dp(8), 0, dp(20)))
            Tab.entries.forEach { t -> r.addView(navItem(t, vertical = true), LinearLayout.LayoutParams(dp(72), WRAP).margins(0, 0, 0, dp(6))) }
            rail = r
            row.addView(r, LinearLayout.LayoutParams(WRAP, MATCH))
            row.addView(View(this).apply { setBackgroundColor(Pal.divider) }, LinearLayout.LayoutParams(hairline(), MATCH))
        } else {
            rail = null
            val b = hbox().apply { setBackgroundColor(Pal.nav); setPadding(dp(4), dp(6), dp(4), dp(6)) }
            Tab.entries.forEach { t -> b.addView(navItem(t, vertical = true), LinearLayout.LayoutParams(0, WRAP, 1f)) }
            bottomBar = b
            column.addView(View(this).apply { setBackgroundColor(Pal.divider) }, LinearLayout.LayoutParams(MATCH, hairline()))
            column.addView(b, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        row.addView(column, LinearLayout.LayoutParams(0, MATCH, 1f))
        root.addView(row, FrameLayout.LayoutParams(MATCH, MATCH))
        root.setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }
        setContentView(root)
        root.requestApplyInsets()
    }

    private fun applyInsets(insets: WindowInsets) {
        val l: Int; val t: Int; val r: Int; val b: Int; val ime: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val s = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            l = s.left; t = s.top; r = s.right; b = s.bottom
            ime = insets.getInsets(WindowInsets.Type.ime()).bottom
        } else @Suppress("DEPRECATION") {
            l = insets.systemWindowInsetLeft; t = insets.systemWindowInsetTop; r = insets.systemWindowInsetRight
            b = insets.stableInsetBottom
            ime = (insets.systemWindowInsetBottom - insets.stableInsetBottom).coerceAtLeast(0)
        }
        root.setPadding(l, 0, r, 0)
        topBar.setPadding(dp(8), t + dp(10), dp(8), dp(6))
        val imeVisible = ime > b
        bottomBar?.let {
            it.visibility = if (imeVisible) View.GONE else View.VISIBLE
            it.setPadding(dp(4), dp(6), dp(4), dp(6) + b)
        }
        rail?.setPadding(dp(8), t + dp(16), dp(8), dp(16) + b)
        val bottomPad = when {
            imeVisible -> ime
            bottomBar == null -> b
            else -> 0
        }
        container.setPadding(0, 0, 0, bottomPad)
    }

    private fun navItem(t: Tab, vertical: Boolean): View {
        val item = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
            background = ripple(null, dpf(14f))
            contentDescription = t.label
            setOnClickListener { showTab(t) }
        }
        val pill = FrameLayout(this)
        val ic = icon(t.icon, Pal.muted, 22)
        pill.addView(ic, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        item.addView(pill, LinearLayout.LayoutParams(dp(52), dp(30)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val label = text(t.label, 11f, Pal.muted, bold = true, lines = 1).apply { gravity = Gravity.CENTER }
        item.addView(label, LinearLayout.LayoutParams(WRAP, WRAP).margins(0, dp(3), 0, 0).apply { gravity = Gravity.CENTER_HORIZONTAL })
        navViews[t] = pill to ic
        item.tag = label
        return item
    }

    private fun updateNav() {
        navViews.forEach { (t, pair) ->
            val (pill, ic) = pair
            val on = t == tab
            pill.background = if (on) rounded(Pal.alpha(Pal.accent, 0.08f), dpf(15f)) else null
            ic.imageTintList = android.content.res.ColorStateList.valueOf(if (on) Pal.header else Pal.muted)
            ((pill.parent as View).tag as? TextView)?.setTextColor(if (on) Pal.header else Pal.muted)
            if (on && Anim.enabled) {
                ic.scaleX = 0.8f; ic.scaleY = 0.8f
                ic.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
            }
        }
    }

    // ------------------------------------------------------------------ navigation

    private fun create(t: Tab): Screen = when (t) {
        Tab.HOME -> HomeScreen(this)
        Tab.DEVICE -> DeviceScreen(this)
        Tab.ACTIVITY -> ActivityScreen(this)
        Tab.APPS -> AppsScreen(this, pendingAppsFilter.takeIf { it >= 0 } ?: 0).also { pendingAppsFilter = -1 }
        Tab.SETTINGS -> SettingsScreen(this)
        Tab.ABOUT -> AboutScreen(this)
    }

    fun showTab(t: Tab, animate: Boolean = true, force: Boolean = false) {
        if (!force && t == tab && stack.isEmpty() && base != null) return
        while (stack.isNotEmpty()) { val s = stack.removeAt(stack.size - 1); container.removeView(s.view); s.destroy() }
        tab = t
        val old = base
        val next = create(t)
        val v = next.build()
        base = next
        container.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        if (old != null) {
            old.destroy()
            val ov = old.view
            if (animate && Anim.enabled) ov.animate().alpha(0f).setDuration(120).withEndAction { container.removeView(ov) }.start()
            else container.removeView(ov)
        }
        if (animate && Anim.enabled) {
            v.alpha = 0f; v.translationY = dp(18).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(60).setDuration(240).setInterpolator(DecelerateInterpolator(2f)).start()
        }
        updateHeader(next)
        updateNav()
        if (resumed) next.onResume()
        updateBackCallback()
    }

    fun openApps(filter: Int) {
        pendingAppsFilter = filter
        showTab(Tab.APPS, force = true)
    }

    fun push(s: Screen) {
        val top = stack.lastOrNull() ?: base
        top?.onPause()
        val v = s.build()
        stack += s
        container.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        v.setBackgroundColor(Pal.bg)
        if (Anim.enabled) {
            v.translationX = container.width.toFloat().coerceAtLeast(dp(300).toFloat())
            v.animate().translationX(0f).setDuration(260).setInterpolator(DecelerateInterpolator(2f))
                .withEndAction { top?.view?.visibility = View.INVISIBLE }.start()
        } else top?.view?.visibility = View.INVISIBLE
        updateHeader(s)
        if (resumed) s.onResume()
        updateBackCallback()
    }

    fun pop() {
        val s = stack.removeLastOrNull() ?: return
        val under = stack.lastOrNull() ?: base
        under?.view?.visibility = View.VISIBLE
        s.destroy()
        val v = s.view
        if (Anim.enabled) v.animate().translationX(container.width.toFloat()).setDuration(220).withEndAction { container.removeView(v) }.start()
        else container.removeView(v)
        under?.let { updateHeader(it); if (resumed) it.onResume() }
        updateBackCallback()
    }

    private fun updateHeader(s: Screen) {
        backBtn.visibility = if (stack.isNotEmpty()) View.VISIBLE else View.GONE
        titleView.text = s.title
        subtitleView.text = s.subtitle.orEmpty()
        subtitleView.visibility = if (s.subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        val ai = s.actionIcon
        actionBtn.visibility = if (ai == null) View.GONE else View.VISIBLE
        ai?.let { actionBtn.setImageResource(it) }
        if (Anim.enabled) { titleView.alpha = 0f; titleView.animate().alpha(1f).setDuration(200).start() }
    }

    /** Lets screens refresh the header (e.g. counts in the subtitle). */
    fun refreshHeader(s: Screen) { if ((stack.lastOrNull() ?: base) === s) { titleView.text = s.title; subtitleView.text = s.subtitle.orEmpty() } }

    // ------------------------------------------------------------------ back handling (predictive back on 33+)

    private fun needsBack() = stack.isNotEmpty() || tab != Tab.HOME

    private fun handleBack() {
        when {
            stack.isNotEmpty() -> pop()
            tab != Tab.HOME -> showTab(Tab.HOME)
        }
    }

    private fun updateBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return
        val d = onBackInvokedDispatcher
        if (needsBack()) {
            if (backCallback == null) {
                val cb = OnBackInvokedCallback { handleBack() }
                d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
                backCallback = cb
            }
        } else {
            (backCallback as? OnBackInvokedCallback)?.let { d.unregisterOnBackInvokedCallback(it) }
            backCallback = null
        }
    }

    @Deprecated("Pre-Android 13 back handling")
    override fun onBackPressed() {
        if (needsBack()) handleBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Re-applies the theme after the user changed it in Settings (keeps the current tab). */
    fun applyTheme() {
        Pal.apply(this, Prefs.themeMode, Prefs.amoled)
        recreate()
    }

    /** Dark status/navigation bar icons on the light theme, light icons on the dark one. */
    private fun applySystemBars() {
        val light = !Pal.dark
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            // window.insetsController dereferences the DecorView; before setContentView it does not exist yet
            // (NullPointerException on Android 11+). Reading window.decorView installs it first.
            window.decorView.windowInsetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else @Suppress("DEPRECATION") {
            var f = window.decorView.systemUiVisibility
            val mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or (if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
            f = if (light) f or mask else f and mask.inv()
            window.decorView.systemUiVisibility = f
        }
    }

    /**
     * Start screen: continues the system splash (same Z, same size, same background) and fades into
     * the app. Skipped when animations are off.
     */
    private fun showIntro() {
        if (!Anim.enabled) return
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(if (Pal.dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            isClickable = true; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val mark = ImageView(this).apply {
            setImageResource(R.drawable.ic_zeta_mark)
            imageTintList = android.content.res.ColorStateList.valueOf(if (Pal.dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt())
        }
        overlay.addView(mark, FrameLayout.LayoutParams(dp(168), dp(168), Gravity.CENTER))
        root.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        mark.animate().scaleX(0.82f).scaleY(0.82f).alpha(0f).setStartDelay(260).setDuration(320)
            .setInterpolator(android.view.animation.AccelerateInterpolator()).start()
        overlay.animate().alpha(0f).setStartDelay(360).setDuration(300)
            .withEndAction { (overlay.parent as? android.view.ViewGroup)?.removeView(overlay) }.start()
    }

    // ------------------------------------------------------------------ image picker
    private var imageCallback: ((android.net.Uri?) -> Unit)? = null

    /** System photo picker (Android 13+) or document picker — no storage permission is requested. */
    fun pickImage(cb: (android.net.Uri?) -> Unit) {
        imageCallback = cb
        val picker = if (Build.VERSION.SDK_INT >= 33) Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*") else null
        val doc = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try { @Suppress("DEPRECATION") startActivityForResult(picker ?: doc, REQ_IMAGE) }
        catch (_: android.content.ActivityNotFoundException) {
            try { @Suppress("DEPRECATION") startActivityForResult(doc, REQ_IMAGE) } catch (_: Exception) { imageCallback = null; cb(null) }
        }
    }

    @Deprecated("Activity result API of the platform Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMAGE) {
            val cb = imageCallback; imageCallback = null
            cb?.invoke(if (resultCode == RESULT_OK) data?.data else null)
        }
    }

    private companion object { const val REQ_IMAGE = 41 }
}
