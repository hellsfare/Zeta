package app.zeta.detect

import android.content.Context
import android.content.SharedPreferences
import app.zeta.App
import app.zeta.core.AppLog
import app.zeta.core.Prefs
import app.zeta.gateway.ApiException
import java.util.Collections
import java.util.concurrent.Executors

/**
 * Turns images into something Discord can show in an activity:
 *  - https URL  -> "mp:external/..." via the external-assets endpoint (needs an Application ID)
 *  - app package -> public Google Play icon URL -> "mp:external/..."
 * Results are cached on disk so each image is resolved only once.
 */
object AssetResolver {
    private const val NONE = "-"
    private lateinit var sp: SharedPreferences
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "zeta-assets").apply { isDaemon = true } }
    private val inflight = Collections.synchronizedSet(HashSet<String>())
    private val api by lazy { app.zeta.gateway.DiscordApi(App.http) }

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("zeta_assets", Context.MODE_PRIVATE)
    }

    fun clearCache() {
        sp.edit().clear().apply()
        AppLog.i("Image cache cleared")
    }

    fun cachedCount(): Int = sp.all.size

    /** Returns the asset key now if known; otherwise starts resolving and calls [onResolved] later. */
    fun forUrl(url: String, onResolved: () -> Unit): String? = forImage(url, Prefs.applicationId.trim().ifEmpty { null }, onResolved)

    /**
     * Resolves an image reference of a custom activity for [appId]:
     * `asset:<id>` → the application's own art asset id (sent as-is, the official path),
     * `mp:…` → unchanged, `https://…` → "mp:external/…" via the external-assets endpoint.
     */
    fun forImage(url: String, appId: String?, onResolved: () -> Unit): String? {
        val u = url.trim()
        if (u.isEmpty() || appId.isNullOrBlank()) return null
        app.zeta.core.CustomRpc.assetId(u)?.let { return it }
        if (u.startsWith("mp:")) return u
        if (!u.startsWith("https://")) return null
        val key = "u:$appId:$u"
        sp.getString(key, null)?.let { return it.takeIf { v -> v != NONE } }
        if (inflight.add(key)) exec.execute {
            try {
                val token = Prefs.token ?: return@execute
                val mp = api.externalAssets(token, appId, listOf(u))[u]
                sp.edit().putString(key, mp ?: NONE).apply()
                if (mp != null) onResolved()
            } catch (e: ApiException) {
                AppLog.w("Image proxy failed (${e.code}) — check the Application ID")
                if (e.code in 400..499 && e.code != 429) sp.edit().putString(key, NONE).apply()
            } catch (e: Exception) {
                AppLog.w("Image proxy error: ${e.message}")
            } finally { inflight.remove(key) }
        }
        return null
    }

    /** Public icon URL of a package from Google Play (cached), or null. */
    fun playIconUrl(pkg: String, onResolved: () -> Unit): String? {
        val key = "p:$pkg"
        sp.getString(key, null)?.let { return it.takeIf { v -> v != NONE } }
        if (inflight.add(key)) exec.execute {
            try {
                val url = api.playStoreIcon(pkg)
                sp.edit().putString(key, url ?: NONE).apply()
                if (url != null) onResolved()
            } catch (e: Exception) {
                AppLog.w("Play icon lookup failed for $pkg: ${e.message}")
            } finally { inflight.remove(key) }
        }
        return null
    }

    fun forPackage(pkg: String, onResolved: () -> Unit): String? {
        val icon = playIconUrl(pkg, onResolved) ?: return null
        return forUrl(icon, onResolved)
    }
}
