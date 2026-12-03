package app.zeta.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import app.zeta.R
import app.zeta.core.AppLog
import app.zeta.ui.kit.BtnStyle
import app.zeta.ui.kit.MATCH
import app.zeta.ui.kit.Pal
import app.zeta.ui.kit.WRAP
import app.zeta.ui.kit.button
import app.zeta.ui.kit.dp
import app.zeta.ui.kit.hbox
import app.zeta.ui.kit.icon
import app.zeta.ui.kit.lp
import app.zeta.ui.kit.margins
import app.zeta.ui.kit.ripple
import app.zeta.ui.kit.text
import app.zeta.ui.kit.vbox
import org.json.JSONTokener

/**
 * Official discord.com login page in a WebView (supports 2FA and captcha). After sign-in the token is
 * read from the page's own localStorage, validated, encrypted and the WebView data is wiped.
 */
class LoginActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private val handler = Handler(Looper.getMainLooper())
    private var done = false

    private val probe = object : Runnable {
        override fun run() {
            if (done || isFinishing) return
            web.evaluateJavascript(JS_PATH) { raw ->
                val path = raw?.trim('"').orEmpty()
                if (path.startsWith("/channels") || path.startsWith("/app") || path.startsWith("/store") || path == "/@me") extract()
            }
            handler.postDelayed(this, 1200)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        val root = vbox().apply { setBackgroundColor(Pal.bg) }
        val bar = hbox().apply { setPadding(dp(8), dp(8), dp(12), dp(8)) }
        val close = icon(R.drawable.ic_close, Pal.header).apply {
            background = ripple(null, dpf2(20f)); setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Закрыть"
            setOnClickListener { finish() }
        }
        bar.addView(close, LinearLayout.LayoutParams(dp(40), dp(40)))
        bar.addView(text("Вход в Discord", 18f, Pal.header, bold = true), LinearLayout.LayoutParams(0, WRAP, 1f).margins(dp(8), 0, 0, 0))
        bar.addView(button("Токен", BtnStyle.SECONDARY, R.drawable.ic_link) { Auth.manualToken(this) { setResult(RESULT_OK); finish() } })
        root.addView(bar)
        root.addView(text("Вход выполняется на официальной странице discord.com. Пароль приложению не передаётся.", 12f, Pal.muted)
            .apply { setPadding(dp(16), 0, dp(16), dp(8)) })
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
        root.addView(progress, lp(MATCH, dp(4)))
        web = WebView(this)
        web.setBackgroundColor(Pal.bg)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = DESKTOP_UA
            setSupportMultipleWindows(false)
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) { progress.visibility = View.GONE }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }
        }
        root.addView(web, lp(MATCH, 0, 1f))
        val frame = FrameLayout(this)
        frame.addView(root)
        frame.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val s = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                v.setPadding(s.left, s.top, s.right, s.bottom)
            } else @Suppress("DEPRECATION") v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(frame)
        web.loadUrl("https://discord.com/login")
        handler.postDelayed(probe, 1500)
    }

    private fun extract() {
        if (done) return
        web.evaluateJavascript(JS_TOKEN) { raw ->
            if (done) return@evaluateJavascript
            val token = try { JSONTokener(raw).nextValue() as? String } catch (_: Exception) { null }
            if (token.isNullOrBlank()) return@evaluateJavascript
            done = true
            handler.removeCallbacks(probe)
            Auth.validateAndSave(this, token) { ok ->
                wipeWebData()
                if (ok) { setResult(RESULT_OK); finish() } else { done = false; handler.postDelayed(probe, 1500) }
            }
        }
    }

    private fun wipeWebData() {
        try {
            web.stopLoading()
            web.clearCache(true)
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies(null)
        } catch (e: Exception) { AppLog.w("WebView cleanup: ${e.message}") }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { web.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun dpf2(v: Float) = v * resources.displayMetrics.density

    companion object {
        private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val JS_PATH = "location.pathname"
        // Discord removes window.localStorage after start-up; a fresh same-origin iframe still exposes it.
        private const val JS_TOKEN = "(function(){try{var i=document.createElement('iframe');i.style.display='none';" +
            "document.body.appendChild(i);var t=i.contentWindow.localStorage.getItem('token');i.remove();" +
            "return t?JSON.parse(t):null}catch(e){return null}})()"
    }
}
