import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import app.zeta.core.CustomRpc
import app.zeta.core.Prefs
import app.zeta.gateway.ActivityType
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.ThemeMode
import app.zeta.ui.screens.CustomListScreen
import app.zeta.ui.screens.CustomStatusScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class SmokeTest {
    private val problems = mutableListOf<String>()
    private var clicks = 0

    private fun idle() = ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)

    private fun seed(theme: ThemeMode, amoled: Boolean) {
        Prefs.themeMode = theme; Prefs.amoled = amoled
        Prefs.saveCustom(CustomRpc(id = "a1", enabled = true, name = "Zeta Test", details = "Строю замок", state = "2 из 4",
            largeImage = "https://example.com/a.png", button1Label = "Сайт", button1Url = "https://example.com", applicationId = "111111111111111111"))
        Prefs.saveCustom(CustomRpc(id = "a2", enabled = false, name = "Второй", type = ActivityType.LISTENING, largeImage = "asset:123456789012345678"))
    }

    private val targets = System.getProperty("targets", "HOME").split(",")

    private fun open(target: String): Pair<ActivityController<MainActivity>, View> {
        val tab = if (target in MainActivity.Tab.entries.map { it.name }) target else "HOME"
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).putExtra("tab", tab)).setup()
        idle()
        val a = c.get()
        when (target) {
            "CUSTOM_LIST" -> a.push(CustomListScreen(a))
            "CUSTOM_NEW" -> a.push(CustomStatusScreen(a, null))
            "CUSTOM_EDIT" -> a.push(CustomStatusScreen(a, "a1"))
        }
        idle()
        val content = a.findViewById<ViewGroup>(android.R.id.content)
        return c to content
    }

    private fun clickables(v: View, out: MutableList<View> = mutableListOf()): MutableList<View> {
        if (!v.isShown) return out
        if (v.hasOnClickListeners() && v.isEnabled) out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) clickables(v.getChildAt(i), out)
        return out
    }

    private fun record(where: String, t: Throwable) {
        val root = generateSequence(t) { it.cause }.last()
        val frames = (t.stackTrace + root.stackTrace).filter { it.className.startsWith("app.zeta") }.take(4).joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        problems += "$where: ${root.javaClass.simpleName}: ${root.message?.take(160)} @ $frames"
    }

    private fun sweep(label: String) {
        for (t in targets) {
            val t0 = System.currentTimeMillis()
            var cur: Pair<ActivityController<MainActivity>, View>? = null
            val n = try { cur = open(t); clickables(cur.second).size } catch (e: Throwable) { record("$label/$t open", e); continue }
            for (i in 0 until n) {
                try {
                    if (cur == null) cur = open(t)
                    val list = clickables(cur!!.second)
                    if (i >= list.size) continue
                    list[i].performClick(); clicks++
                    idle()
                    ShadowDialog.getLatestDialog()?.let { d -> if (d.isShowing) { d.dismiss(); idle() } }
                    ShadowDialog.reset()
                    // a click that navigated away / recreated the activity -> start this screen again
                    val a = cur!!.first.get()
                    if (a.isFinishing || a.isDestroyed || !cur!!.second.isAttachedToWindow || clickables(cur!!.second).size != list.size) {
                        try { cur!!.first.pause().stop().destroy() } catch (_: Throwable) {}
                        cur = null
                    }
                } catch (e: Throwable) {
                    record("$label/$t click#$i", e)
                    try { cur?.first?.pause()?.stop()?.destroy() } catch (_: Throwable) {}
                    cur = null
                }
            }
            try { cur?.first?.pause()?.stop()?.destroy() } catch (e: Throwable) { record("$label/$t destroy", e) }
            println("  $label/$t: $n clickable, ${System.currentTimeMillis() - t0} ms, problems so far ${problems.size}")
        }
    }

    @Test fun run() {
        val dark = System.getProperty("theme", "light") == "dark"
        seed(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dark); sweep(if (dark) "dark" else "light"); report()
    }

    private fun report() {
        println("clicks=$clicks problems=${problems.size}")
        problems.distinct().forEach { println("PROBLEM $it") }
    }
}
