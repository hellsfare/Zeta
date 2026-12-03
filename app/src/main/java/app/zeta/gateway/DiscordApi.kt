package app.zeta.gateway

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

class ApiException(val code: Int, message: String) : IOException(message)

/** Minimal Discord / Google Play HTTP helper. All calls are blocking: run them off the main thread. */
class DiscordApi(private val http: OkHttpClient, private val base: String = "https://discord.com/api/v10") {

    fun fetchMe(token: String): GatewayUser {
        val req = Request.Builder().url("$base/users/@me").header("Authorization", token).build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw ApiException(r.code, if (r.code == 401) "Токен недействителен" else "HTTP ${r.code}")
            return GatewayUser.fromJson(JSONObject(body))
        }
    }

    /**
     * Converts public https image URLs into Discord media-proxy asset keys ("mp:external/...")
     * that can be used as activity images. Requires the ID of any Discord application.
     */
    fun externalAssets(token: String, applicationId: String, urls: List<String>): Map<String, String> {
        val payload = JSONObject().put("urls", JSONArray(urls)).toString()
        val req = Request.Builder()
            .url("$base/applications/$applicationId/external-assets")
            .header("Authorization", token)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw ApiException(r.code, "external-assets HTTP ${r.code}")
            val arr = JSONArray(body)
            val out = HashMap<String, String>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val path = o.optString("external_asset_path")
                if (path.isNotEmpty()) out[o.optString("url")] = "mp:$path"
            }
            // Discord returns entries in request order; fall back to positional mapping.
            if (out.size < urls.size && arr.length() == urls.size) {
                for (i in urls.indices) {
                    val path = arr.getJSONObject(i).optString("external_asset_path")
                    if (path.isNotEmpty()) out.putIfAbsent(urls[i], "mp:$path")
                }
            }
            return out
        }
    }

    /** One Rich Presence art asset of a Discord application. */
    data class AppAsset(val id: String, val name: String)

    /**
     * Lists the Rich Presence art assets of an application (the same list the Developer Portal shows).
     * Public endpoint: no token is sent.
     */
    fun listAppAssets(applicationId: String): List<AppAsset> {
        val req = Request.Builder().url("$base/oauth2/applications/$applicationId/assets").build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw ApiException(r.code, "assets HTTP ${r.code}")
            val arr = JSONArray(body)
            return (0 until arr.length()).map { arr.getJSONObject(it) }.map { AppAsset(it.optString("id"), it.optString("name")) }
        }
    }

    /**
     * Uploads an image as a Rich Presence art asset of the user's own application — exactly what the
     * Developer Portal does. Only works for applications the logged-in account owns (or is a team
     * member of); Discord answers 401/403/404 otherwise. Returns the new asset.
     */
    fun uploadAppAsset(token: String, applicationId: String, name: String, dataUri: String): AppAsset {
        val payload = JSONObject().put("name", name).put("image", dataUri).put("type", "1").toString()
        val req = Request.Builder()
            .url("$base/oauth2/applications/$applicationId/assets")
            .header("Authorization", token)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = when (r.code) {
                    401, 403, 404 -> "Нет доступа: загружать картинки можно только в своё приложение Discord (Developer Portal)"
                    413 -> "Файл слишком большой"
                    429 -> "Слишком много загрузок, попробуйте через минуту"
                    else -> "Discord отклонил картинку (HTTP ${r.code})" + (try { JSONObject(body).optString("message").takeIf { it.isNotBlank() }?.let { ": $it" } ?: "" } catch (_: Exception) { "" })
                }
                throw ApiException(r.code, msg)
            }
            val o = JSONObject(body)
            return AppAsset(o.optString("id"), o.optString("name", name))
        }
    }

    /** Looks up the public Google Play icon URL of an app (null when the app is not on Play). */
    fun playStoreIcon(pkg: String): String? {
        val req = Request.Builder()
            .url("https://play.google.com/store/apps/details?id=$pkg&hl=en")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36")
            .build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw ApiException(r.code, "play HTTP ${r.code}")
            val html = r.body?.string() ?: return null
            val m = Regex("<meta\\s+property=\"og:image\"\\s+content=\"([^\"]+)\"").find(html)
                ?: Regex("content=\"([^\"]+)\"\\s+property=\"og:image\"").find(html)
            return m?.groupValues?.get(1)?.replace("&amp;", "&")
        }
    }
}
