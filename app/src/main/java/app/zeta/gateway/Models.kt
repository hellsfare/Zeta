package app.zeta.gateway

import org.json.JSONArray
import org.json.JSONObject

/** Logger abstraction so the gateway stays plain-JVM (unit-testable without Android). */
fun interface GwLog {
    fun log(level: Char, message: String)
}

/** Client properties sent in IDENTIFY. They decide whether Discord shows the user as mobile or desktop. */
data class ClientProfile(
    val os: String,
    val browser: String,
    val device: String,
    val osVersion: String,
    val locale: String,
    val userAgent: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("os", os)
        .put("browser", browser)
        .put("device", device)
        .put("os_version", osVersion)
        .put("system_locale", locale)
}

/** Discord activity types that a client may set. */
object ActivityType {
    const val PLAYING = 0
    const val LISTENING = 2
    const val WATCHING = 3
    const val COMPETING = 5
    val ALL = intArrayOf(PLAYING, WATCHING, LISTENING, COMPETING)
}

data class ActivityButton(val label: String, val url: String)

data class ActivitySpec(
    val name: String,
    val type: Int = ActivityType.PLAYING,
    val details: String? = null,
    val state: String? = null,
    val startMs: Long? = null,
    val largeImage: String? = null,
    val largeText: String? = null,
    val smallImage: String? = null,
    val smallText: String? = null,
    val applicationId: String? = null,
    val buttons: List<ActivityButton> = emptyList(),
    /** Discord `status_display_type`: 1 = show state, 2 = show details in the member list (null = name). */
    val statusDisplayType: Int? = null,
    /** Local-only hints for the UI (never sent to Discord). */
    val localPackage: String? = null,
    val localLargeUrl: String? = null,
    val localSmallUrl: String? = null,
    val isCustom: Boolean = false,
    val localId: String? = null,
) {
    fun toJson(): JSONObject {
        val o = JSONObject().put("name", name.take(128)).put("type", type)
        details?.takeIf { it.isNotBlank() }?.let { o.put("details", it.take(128)) }
        state?.takeIf { it.isNotBlank() }?.let { o.put("state", it.take(128)) }
        startMs?.let { o.put("timestamps", JSONObject().put("start", it)) }
        applicationId?.takeIf { it.isNotBlank() }?.let { o.put("application_id", it) }
        statusDisplayType?.let { o.put("status_display_type", it) }
        val assets = JSONObject()
        largeImage?.let { assets.put("large_image", it) }
        largeText?.takeIf { it.isNotBlank() }?.let { assets.put("large_text", it.take(128)) }
        smallImage?.let { assets.put("small_image", it) }
        smallText?.takeIf { it.isNotBlank() }?.let { assets.put("small_text", it.take(128)) }
        if (assets.length() > 0) o.put("assets", assets)
        val valid = buttons.filter { it.label.isNotBlank() && it.url.startsWith("http") }.take(2)
        if (valid.isNotEmpty()) {
            o.put("buttons", JSONArray(valid.map { it.label.take(32) }))
            o.put("metadata", JSONObject().put("button_urls", JSONArray(valid.map { it.url.take(512) })))
        }
        return o
    }

    /** Equality used for de-duplicating gateway sends (ignores local-only fields). */
    fun wireEquals(other: ActivitySpec): Boolean = toJson().toString() == other.toJson().toString()
}

data class PresenceSnapshot(val status: String, val activities: List<ActivitySpec>) {
    fun toJson(): JSONObject = JSONObject()
        .put("since", 0)
        .put("activities", JSONArray(activities.map { it.toJson() }))
        .put("status", status)
        .put("afk", false)

    fun wireString(): String = toJson().toString()

    companion object {
        val EMPTY = PresenceSnapshot("online", emptyList())
    }
}

data class GatewayUser(
    val id: String,
    val username: String,
    val globalName: String?,
    val avatar: String?,
) {
    val displayName: String get() = globalName?.takeIf { it.isNotBlank() } ?: username
    fun avatarUrl(size: Int = 128): String? =
        avatar?.let { "https://cdn.discordapp.com/avatars/$id/$it.png?size=$size" }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("username", username)
        .put("global_name", globalName ?: JSONObject.NULL).put("avatar", avatar ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject): GatewayUser = GatewayUser(
            id = o.getString("id"),
            username = o.optString("username"),
            globalName = o.optString("global_name").takeIf { !o.isNull("global_name") && it.isNotEmpty() },
            avatar = o.optString("avatar").takeIf { !o.isNull("avatar") && it.isNotEmpty() },
        )
    }
}
