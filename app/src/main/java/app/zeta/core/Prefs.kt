package app.zeta.core

import android.content.Context
import android.content.SharedPreferences
import app.zeta.gateway.ActivityType
import app.zeta.gateway.GatewayUser
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** All persistent settings. Survives restarts; changes are broadcast to in-process listeners. */
object Prefs {
    private lateinit var sp: SharedPreferences
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    private val spListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null) listeners.forEach { it(key) }
    }
    @Volatile private var cachedToken: String? = null

    const val K_TOKEN = "token_enc"
    const val K_PRESENCE = "presence_enabled"
    const val K_DEVICE = "device_mode"
    const val K_STATUS = "online_status"
    const val K_ACTIVITY = "activity_enabled"
    const val K_DETECTION = "detection_enabled"
    const val K_GAMES = "show_games"
    const val K_APPS = "show_apps"
    const val K_GAME_TYPE = "game_type"
    const val K_APP_TYPE = "app_type"
    const val K_INTERVAL = "poll_interval"
    const val K_CLEAR_OFF = "clear_screen_off"
    const val K_ICONS = "show_icons"
    const val K_APP_ID = "application_id"
    const val K_EXCLUDED = "excluded"
    const val K_MARK_GAME = "mark_game"
    const val K_MARK_APP = "mark_app"
    const val K_CUSTOM_ON = "custom_enabled"
    const val K_CUSTOM_LEGACY = "custom_rpc"
    const val K_CUSTOM_LIST = "custom_list"
    const val K_THEME = "theme_mode"
    const val K_BOOT = "start_on_boot"
    const val K_AMOLED = "amoled"
    const val K_ANIM = "animations"
    const val K_DISCLAIMER = "disclaimer_ok"
    const val K_USER = "user_json"
    const val K_NOWPLAYING = "now_playing"

    /** Settings-type apps are hidden by default (the user can re-enable them in Applications). */
    val DEFAULT_EXCLUDED = setOf(
        "com.android.settings", "com.miui.securitycenter", "com.android.vending",
        "com.google.android.permissioncontroller", "com.android.camera", "com.miui.home",
    )

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("zeta_settings", Context.MODE_PRIVATE)
        sp.registerOnSharedPreferenceChangeListener(spListener)
        if (!sp.contains(K_EXCLUDED)) sp.edit().putStringSet(K_EXCLUDED, DEFAULT_EXCLUDED).apply()
    }

    fun addListener(l: (String) -> Unit): () -> Unit {
        listeners += l
        return { listeners -= l }
    }

    // --- account
    var token: String?
        get() {
            cachedToken?.let { return it }
            val enc = sp.getString(K_TOKEN, null) ?: return null
            return SecureStore.decrypt(enc).also { cachedToken = it }
        }
        set(v) {
            cachedToken = v
            if (v.isNullOrBlank()) sp.edit().remove(K_TOKEN).remove(K_USER).apply()
            else sp.edit().putString(K_TOKEN, SecureStore.encrypt(v.trim())).apply()
        }

    val hasToken: Boolean get() = sp.contains(K_TOKEN)

    var user: GatewayUser?
        get() = sp.getString(K_USER, null)?.let { try { GatewayUser.fromJson(JSONObject(it)) } catch (_: Exception) { null } }
        set(v) { sp.edit().putString(K_USER, v?.toJson()?.toString()).apply() }

    // --- presence / device
    var presenceEnabled by bool(K_PRESENCE, false)
    var deviceMode: DeviceMode
        get() = DeviceMode.of(sp.getString(K_DEVICE, null))
        set(v) { sp.edit().putString(K_DEVICE, v.key).apply() }
    var onlineStatus: OnlineStatus
        get() = OnlineStatus.of(sp.getString(K_STATUS, null))
        set(v) { sp.edit().putString(K_STATUS, v.key).apply() }

    // --- activity
    var activityEnabled by bool(K_ACTIVITY, true)
    var detectionEnabled by bool(K_DETECTION, true)
    var showGames by bool(K_GAMES, true)
    var showApps by bool(K_APPS, true)
    var gameType by int(K_GAME_TYPE, ActivityType.PLAYING)
    var appType by int(K_APP_TYPE, ActivityType.PLAYING)
    var pollIntervalSec by int(K_INTERVAL, 5)
    var clearOnScreenOff by bool(K_CLEAR_OFF, true)
    var showIcons by bool(K_ICONS, false)
    var applicationId by str(K_APP_ID, "")
    var nowPlayingEnabled by bool(K_NOWPLAYING, false)

    var excluded: Set<String>
        get() = HashSet(sp.getStringSet(K_EXCLUDED, emptySet()) ?: emptySet())
        set(v) { sp.edit().putStringSet(K_EXCLUDED, HashSet(v)).apply() }
    var markedGames: Set<String>
        get() = HashSet(sp.getStringSet(K_MARK_GAME, emptySet()) ?: emptySet())
        set(v) { sp.edit().putStringSet(K_MARK_GAME, HashSet(v)).apply() }
    var markedApps: Set<String>
        get() = HashSet(sp.getStringSet(K_MARK_APP, emptySet()) ?: emptySet())
        set(v) { sp.edit().putStringSet(K_MARK_APP, HashSet(v)).apply() }

    fun setExcluded(pkg: String, excludedNow: Boolean) {
        excluded = excluded.toMutableSet().apply { if (excludedNow) add(pkg) else remove(pkg) }
    }

    // --- custom activities (several; every enabled one is sent)
    /** Master switch for all custom activities. */
    var customEnabled: Boolean
        get() = sp.getBoolean(K_CUSTOM_ON, false)
        set(v) { sp.edit().putBoolean(K_CUSTOM_ON, v).apply() }

    @get:Synchronized
    val customList: List<CustomRpc>
        get() {
            val raw = sp.getString(K_CUSTOM_LIST, null)
            if (raw != null) return CustomRpc.listFromJson(raw)
            // one-time migration from the single "custom_rpc" of earlier versions
            val legacy = sp.getString(K_CUSTOM_LEGACY, null) ?: return emptyList()
            val one = try { CustomRpc.fromJsonObject(org.json.JSONObject(legacy)).copy(enabled = true) } catch (_: Exception) { return emptyList() }
            val l = if (one.name.isBlank()) emptyList() else listOf(one)
            sp.edit().putString(K_CUSTOM_LIST, CustomRpc.listToJson(l)).remove(K_CUSTOM_LEGACY).apply()
            return l
        }

    fun customById(id: String?): CustomRpc? = id?.let { i -> customList.firstOrNull { it.id == i } }

    @Synchronized
    fun saveCustom(c: CustomRpc) {
        val l = customList.toMutableList()
        val i = l.indexOfFirst { it.id == c.id }
        if (i >= 0) l[i] = c else l += c
        sp.edit().putString(K_CUSTOM_LIST, CustomRpc.listToJson(l)).apply()
    }

    @Synchronized
    fun deleteCustom(id: String) {
        sp.edit().putString(K_CUSTOM_LIST, CustomRpc.listToJson(customList.filterNot { it.id == id })).apply()
    }

    /** Enables/disables one activity; enabling restarts its elapsed timer. */
    fun setCustomActive(id: String, on: Boolean) {
        val c = customById(id) ?: return
        saveCustom(c.copy(enabled = on, since = if (on && !c.enabled) System.currentTimeMillis() else c.since))
        if (on && !customEnabled) customEnabled = true
    }

    /** Enabled activities in list order, capped to [MAX_CUSTOM_SENT]. */
    fun activeCustom(): List<CustomRpc> = if (!customEnabled) emptyList() else customList.filter { it.enabled && it.name.isNotBlank() }.take(MAX_CUSTOM_SENT)

    const val MAX_CUSTOM_SENT = 5

    // --- app
    var startOnBoot by bool(K_BOOT, true)
    var amoled by bool(K_AMOLED, false)
    var themeMode: app.zeta.ui.kit.ThemeMode
        get() = app.zeta.ui.kit.ThemeMode.of(sp.getString(K_THEME, null))
        set(v) { sp.edit().putString(K_THEME, v.key).apply() }
    var animations by bool(K_ANIM, true)
    var disclaimerAccepted by bool(K_DISCLAIMER, false)

    fun resetSettings() {
        val keepToken = sp.getString(K_TOKEN, null)
        val keepUser = sp.getString(K_USER, null)
        val keepDisclaimer = disclaimerAccepted
        sp.edit().clear().putStringSet(K_EXCLUDED, DEFAULT_EXCLUDED)
            .putString(K_TOKEN, keepToken).putString(K_USER, keepUser)
            .putBoolean(K_DISCLAIMER, keepDisclaimer).apply()
    }

    // --- delegates
    private fun bool(key: String, def: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getBoolean(key, def)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { sp.edit().putBoolean(key, value).apply() }
    }
    private fun int(key: String, def: Int) = object : ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getInt(key, def)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { sp.edit().putInt(key, value).apply() }
    }
    private fun str(key: String, def: String) = object : ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getString(key, def) ?: def
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) { sp.edit().putString(key, value).apply() }
    }
}
