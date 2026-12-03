package app.zeta.core

import app.zeta.gateway.ActivityButton
import app.zeta.gateway.ActivityType
import org.json.JSONArray
import org.json.JSONObject

/**
 * One user-defined Rich Presence activity. Zeta keeps a list of them; every enabled one is sent.
 *
 * Image fields accept:
 *  - `https://…`      public image, proxied by Discord ("mp:external/…", needs an Application ID)
 *  - `asset:<id>`     Rich Presence art asset of the Discord application (Developer Portal or
 *                     uploaded from the gallery in Zeta) — the officially supported image source
 *  - `mp:…`           an already-resolved media-proxy key
 */
data class CustomRpc(
    val id: String = newId(),
    val enabled: Boolean = false,
    /** When the activity was last switched on — start of the elapsed timer. */
    val since: Long = System.currentTimeMillis(),
    val name: String = "",
    val type: Int = ActivityType.PLAYING,
    val details: String = "",
    val state: String = "",
    val largeImage: String = "",
    val largeText: String = "",
    val smallImage: String = "",
    val smallText: String = "",
    val button1Label: String = "",
    val button1Url: String = "",
    val button2Label: String = "",
    val button2Url: String = "",
    /** 0 = no timer, 1 = elapsed since enabled/saved. */
    val timerMode: Int = 1,
    /** Optional per-activity Discord Application ID (overrides the global one from Settings). */
    val applicationId: String = "",
    /** Which line Discord shows in the member list: 0 = name, 1 = state, 2 = details. */
    val statusDisplay: Int = 0,
) {
    fun buttons(): List<ActivityButton> = listOf(
        ActivityButton(button1Label.trim(), button1Url.trim()),
        ActivityButton(button2Label.trim(), button2Url.trim()),
    ).filter { it.label.isNotEmpty() && it.url.isNotEmpty() }

    /** Application ID actually used for this activity (own override, then global setting). */
    fun effectiveAppId(global: String): String = applicationId.trim().ifEmpty { global.trim() }

    fun toJsonObject(): JSONObject = JSONObject()
        .put("id", id).put("enabled", enabled).put("since", since)
        .put("name", name).put("type", type).put("details", details).put("state", state)
        .put("largeImage", largeImage).put("largeText", largeText)
        .put("smallImage", smallImage).put("smallText", smallText)
        .put("b1l", button1Label).put("b1u", button1Url).put("b2l", button2Label).put("b2u", button2Url)
        .put("timer", timerMode).put("appId", applicationId).put("sdt", statusDisplay)

    /** Returns a list of human readable problems (empty = valid). */
    fun validate(): List<String> {
        val p = mutableListOf<String>()
        if (name.isBlank()) p += "Укажите название активности"
        if (name.length > 128) p += "Название длиннее 128 символов"
        if (details.length > 128 || state.length > 128) p += "Описание и состояние — максимум 128 символов"
        if (applicationId.isNotBlank() && !applicationId.trim().matches(SNOWFLAKE)) p += "Application ID — это число из 17–20 цифр"
        for ((label, img) in listOf("Большое изображение" to largeImage, "Малое изображение" to smallImage)) {
            if (img.isNotBlank() && !isImageRef(img)) p += "$label: нужна ссылка https:// или картинка из галереи/ассетов"
        }
        for ((l, u) in listOf(button1Label to button1Url, button2Label to button2Url)) {
            if (l.isBlank() != u.isBlank()) p += "У кнопки должны быть и текст, и ссылка"
            if (l.length > 32) p += "Текст кнопки — максимум 32 символа"
            if (u.isNotBlank() && !(u.startsWith("https://") || u.startsWith("http://"))) p += "Ссылка кнопки должна начинаться с https://"
        }
        return p.distinct()
    }

    companion object {
        val SNOWFLAKE = Regex("^\\d{17,20}$")
        private val ASSET = Regex("^asset:\\d{17,20}$")

        fun newId(): String = java.lang.Long.toString(System.nanoTime() xor (Math.random() * Long.MAX_VALUE).toLong(), 36).trimStart('-')

        fun isImageRef(v: String): Boolean { val s = v.trim(); return s.startsWith("https://") || s.startsWith("mp:") || ASSET.matches(s) }

        /** Art-asset id from an `asset:<id>` reference, else null. */
        fun assetId(v: String): String? = v.trim().takeIf { ASSET.matches(it) }?.removePrefix("asset:")

        /** URL used for the in-app preview of an image reference. */
        fun previewUrl(v: String, appId: String): String? {
            val s = v.trim()
            assetId(s)?.let { id -> return if (appId.isNotBlank()) "https://cdn.discordapp.com/app-assets/${appId.trim()}/$id.png?size=256" else null }
            if (s.startsWith("mp:external/")) return "https://media.discordapp.net/" + s.removePrefix("mp:")
            return s.takeIf { it.startsWith("https://") }
        }

        fun fromJsonObject(o: JSONObject): CustomRpc = CustomRpc(
            id = o.optString("id").ifBlank { newId() },
            enabled = o.optBoolean("enabled", false),
            since = o.optLong("since", System.currentTimeMillis()),
            name = o.optString("name"), type = o.optInt("type", 0), details = o.optString("details"), state = o.optString("state"),
            largeImage = o.optString("largeImage"), largeText = o.optString("largeText"),
            smallImage = o.optString("smallImage"), smallText = o.optString("smallText"),
            button1Label = o.optString("b1l"), button1Url = o.optString("b1u"),
            button2Label = o.optString("b2l"), button2Url = o.optString("b2u"),
            timerMode = o.optInt("timer", 1), applicationId = o.optString("appId"), statusDisplay = o.optInt("sdt", 0),
        )

        fun listFromJson(s: String?): List<CustomRpc> {
            if (s.isNullOrBlank()) return emptyList()
            return try {
                val a = JSONArray(s)
                (0 until a.length()).map { fromJsonObject(a.getJSONObject(it)) }
            } catch (_: Exception) { emptyList() }
        }

        fun listToJson(l: List<CustomRpc>): String = JSONArray(l.map { it.toJsonObject() }).toString()

        fun typeTitle(type: Int): String = when (type) {
            ActivityType.LISTENING -> "Слушает"
            ActivityType.WATCHING -> "Смотрит"
            ActivityType.COMPETING -> "Соревнуется"
            else -> "Играет"
        }

        fun typeHeader(type: Int): String = when (type) {
            ActivityType.LISTENING -> "СЛУШАЕТ"
            ActivityType.WATCHING -> "СМОТРИТ"
            ActivityType.COMPETING -> "СОРЕВНУЕТСЯ В"
            else -> "ИГРАЕТ В"
        }

        val STATUS_DISPLAY_TITLES = listOf("Название", "Состояние", "Описание")
    }
}
