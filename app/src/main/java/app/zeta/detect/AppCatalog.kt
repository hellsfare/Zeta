package app.zeta.detect

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import app.zeta.core.AppLog
import app.zeta.core.Observable
import app.zeta.core.Prefs
import java.text.Collator
import java.util.concurrent.Executors

/** Launchable installed apps (visible through the manifest <queries> declaration — no QUERY_ALL_PACKAGES). */
object AppCatalog {
    data class Entry(val pkg: String, val label: String, val autoGame: Boolean, val system: Boolean)

    @Volatile var entries: List<Entry> = emptyList()
        private set
    @Volatile var homePackages: Set<String> = emptySet()
        private set
    private val byPkg = HashMap<String, Entry>()
    val version = Observable(0)
    val loading = Observable(false)
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "zeta-catalog").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    /** Packages that never produce an activity: this app and the system UI keep the previous activity. */
    fun isTransparent(ctx: Context, pkg: String) =
        pkg == ctx.packageName || pkg == "com.android.systemui" || pkg == "android"

    fun isHome(pkg: String) = pkg in homePackages

    /** Never broadcast Discord itself. */
    fun isNeverShown(pkg: String) = pkg == "com.discord" || pkg.startsWith("com.discord.")

    fun ensureLoaded(ctx: Context) {
        if (entries.isEmpty() && !loading.value) refresh(ctx)
    }

    fun refresh(ctx: Context, done: (() -> Unit)? = null) {
        val app = ctx.applicationContext
        loading.set(true)
        exec.execute {
            try {
                val pm = app.packageManager
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val res = if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0L))
                          else @Suppress("DEPRECATION") pm.queryIntentActivities(launcher, 0)
                val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                val homes = (if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(homeIntent, PackageManager.ResolveInfoFlags.of(0L))
                             else @Suppress("DEPRECATION") pm.queryIntentActivities(homeIntent, 0))
                    .map { it.activityInfo.packageName }.toSet()
                val seen = HashSet<String>()
                val list = ArrayList<Entry>()
                for (ri in res) {
                    val ai = ri.activityInfo?.applicationInfo ?: continue
                    val pkg = ai.packageName
                    if (!seen.add(pkg) || pkg == app.packageName || pkg in homes) continue
                    val label = try { ai.loadLabel(pm).toString() } catch (_: Exception) { pkg }
                    list += Entry(pkg, label, isGameInfo(ai), (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
                }
                val coll = Collator.getInstance()
                list.sortWith { a, b -> coll.compare(a.label, b.label) }
                synchronized(byPkg) { byPkg.clear(); list.forEach { byPkg[it.pkg] = it } }
                entries = list
                homePackages = homes
                AppLog.i("App catalog loaded: ${list.size} apps (${list.count { it.autoGame }} games)")
            } catch (e: Exception) {
                AppLog.e("App catalog failed: ${e.message}")
            } finally {
                loading.set(false)
                version.set(version.value + 1)
                done?.let { Observable.main.post(it) }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun isGameInfo(ai: ApplicationInfo): Boolean =
        (Build.VERSION.SDK_INT >= 26 && ai.category == ApplicationInfo.CATEGORY_GAME) ||
            (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0

    fun find(pkg: String): Entry? = synchronized(byPkg) { byPkg[pkg] }

    /** Label for any package, including ones not in the launcher list. */
    fun label(ctx: Context, pkg: String): String = find(pkg)?.label ?: try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    fun isGame(ctx: Context, pkg: String): Boolean {
        if (pkg in Prefs.markedGames) return true
        if (pkg in Prefs.markedApps) return false
        find(pkg)?.let { return it.autoGame }
        return try { isGameInfo(ctx.packageManager.getApplicationInfo(pkg, 0)) } catch (_: Exception) { false }
    }

    /** Why an app would or would not be shown right now. */
    fun displayDecision(ctx: Context, pkg: String): Pair<Boolean, String> {
        if (isNeverShown(pkg)) return false to "Discord не отображается"
        if (!Prefs.activityEnabled) return false to "Отображение активности выключено"
        if (pkg in Prefs.excluded) return false to "В списке исключений"
        val game = isGame(ctx, pkg)
        if (game && !Prefs.showGames) return false to "Показ игр выключен"
        if (!game && !Prefs.showApps) return false to "Показ приложений выключен"
        return true to "Показывается в Discord"
    }
}
