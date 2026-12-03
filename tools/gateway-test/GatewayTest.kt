import app.zeta.gateway.*
import app.zeta.core.CustomRpc
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

// JVM integration test: drives the real GatewayClient against mock_gateway.py.
val port = System.getProperty("port", "8765").toInt()
val events = File(System.getProperty("events", "events.jsonl"))
var failures = 0
var passes = 0
fun check(name: String, ok: Boolean, info: String = "") {
    if (ok) { passes++; println("PASS  $name") } else { failures++; println("FAIL  $name  $info") }
}
fun ev(): List<JSONObject> = if (events.exists()) events.readLines().filter { it.isNotBlank() }.map { JSONObject(it) } else emptyList()
fun waitFor(timeoutMs: Long, cond: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(50) }
    return cond()
}

val mobile = ClientProfile("Android", "Discord Android", "23113RKC6G", "16", "ru-RU", "Dalvik/2.1.0 (Linux; Android 16)")
val desktop = ClientProfile("Windows", "Discord Client", "", "10.0.22631", "ru-RU", "Dalvik/2.1.0 (Linux; Android 16)")

class L : GatewayClient.Listener {
    val states = CopyOnWriteArrayList<String>()
    val readies = CopyOnWriteArrayList<GatewayUser>()
    val authFails = CopyOnWriteArrayList<Int>()
    val sent = CopyOnWriteArrayList<PresenceSnapshot>()
    override fun onState(state: GatewayClient.State, detail: String?) { states += state.name; println("   state=$state ${detail ?: ""}") }
    override fun onReady(user: GatewayUser) { readies += user }
    override fun onAuthFailed(code: Int, reason: String) { authFails += code }
    override fun onPresenceSent(presence: PresenceSnapshot) { sent += presence }
}

fun main() {
    val http = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build()
    val control: WebSocket = http.newWebSocket(Request.Builder().url("ws://127.0.0.1:$port/control").build(), object : WebSocketListener() {})
    val log = GwLog { lvl, m -> println("   [$lvl] $m") }
    val l = L()
    val gw = GatewayClient(http, l, log, "ws://127.0.0.1:$port", minPresenceIntervalMs = 1_500)

    // 1. Mobile identify + READY parsing
    val act = ActivitySpec(name = "Genshin Impact", type = ActivityType.PLAYING, startMs = 1_700_000_000_000, largeImage = "mp:external/abc/https/x.png", applicationId = "123456789012345678")
    gw.start("tok-1234567890", mobile, PresenceSnapshot("online", emptyList()))
    check("READY received (mobile)", waitFor(8000) { l.readies.isNotEmpty() })
    val u = l.readies.firstOrNull()
    check("READY user parsed via JsonScan (escaped quotes/unicode)", u?.username == "tester" && u.globalName == "Test \"User\" \u2603" && u.id == "80351110224678912", "$u")
    val id1 = ev().firstOrNull { it.getString("ev") == "identify" }
    val p1 = id1?.getJSONObject("props")
    check("IDENTIFY mobile: os=Android browser='Discord Android' device=model", p1?.getString("os") == "Android" && p1.getString("browser") == "Discord Android" && p1.getString("device") == "23113RKC6G", "$p1")
    check("IDENTIFY carries token", id1?.getString("token") == "tok-1234567890")
    check("state reached READY", l.states.contains("READY"), "${l.states}")

    // 2. Heartbeats
    check("heartbeats sent + acked", waitFor(3000) { ev().count { it.getString("ev") == "heartbeat" } >= 2 })

    // 3. Presence update, rate limit and dedupe
    gw.updatePresence(PresenceSnapshot("dnd", listOf(act)))
    check("presence update reaches server", waitFor(4000) { ev().any { it.getString("ev") == "presence" && it.toString().contains("Genshin Impact") } })
    val pres = ev().last { it.getString("ev") == "presence" }.getJSONObject("d")
    check("presence payload shape (status/activity/type/assets/timestamps)", pres.getString("status") == "dnd" &&
        pres.getJSONArray("activities").getJSONObject(0).getInt("type") == 0 &&
        pres.getJSONArray("activities").getJSONObject(0).optJSONObject("timestamps")?.optLong("start") == 1_700_000_000_000 &&
        pres.getJSONArray("activities").getJSONObject(0).optJSONObject("assets")?.optString("large_image") == "mp:external/abc/https/x.png", pres.toString())
    val before = ev().count { it.getString("ev") == "presence" }
    gw.updatePresence(PresenceSnapshot("dnd", listOf(act)))  // identical -> deduped
    gw.updatePresence(PresenceSnapshot("idle", listOf(act)))
    gw.updatePresence(PresenceSnapshot("online", listOf(act))) // burst -> only the latest should go out
    Thread.sleep(3500)
    val after = ev().filter { it.getString("ev") == "presence" }
    check("burst coalesced + deduped (1 extra update, latest status)", after.size - before == 1 && after.last().getJSONObject("d").getString("status") == "online", "extra=${after.size - before}")

    // 3b. Zeta: several custom activities, status_display_type, art-asset ids, per-activity app id
    val c1 = CustomRpc(name = "Zeta Test", details = "Строю замок", state = "2 из 4", largeImage = "asset:123456789012345678",
        timerMode = 1, statusDisplay = 2, applicationId = "111111111111111111", enabled = true)
    val c2 = CustomRpc(name = "Второй", type = ActivityType.LISTENING, largeImage = "https://example.com/a.png", enabled = true)
    check("CustomRpc: valid activities pass validation", c1.validate().isEmpty() && c2.validate().isEmpty(), "${c1.validate()} ${c2.validate()}")
    check("CustomRpc: list JSON round-trip", CustomRpc.listFromJson(CustomRpc.listToJson(listOf(c1, c2))) == listOf(c1, c2))
    check("CustomRpc: bad app id + non-https image rejected", CustomRpc(name = "x", applicationId = "abc", largeImage = "ftp://x").validate().size == 2)
    check("CustomRpc: per-activity app id overrides global", c1.effectiveAppId("999999999999999999") == "111111111111111111" && c2.effectiveAppId("999999999999999999") == "999999999999999999")
    check("CustomRpc: asset preview URL", CustomRpc.previewUrl("asset:123456789012345678", "111111111111111111") == "https://cdn.discordapp.com/app-assets/111111111111111111/123456789012345678.png?size=256")
    val s1 = ActivitySpec(name = c1.name, type = c1.type, details = c1.details, state = c1.state, startMs = c1.since,
        largeImage = CustomRpc.assetId(c1.largeImage), applicationId = c1.effectiveAppId(""), statusDisplayType = 2, isCustom = true)
    val s2 = ActivitySpec(name = c2.name, type = c2.type, applicationId = "222222222222222222", isCustom = true)
    gw.updatePresence(PresenceSnapshot("online", listOf(s1, s2, act)))
    check("multi-activity presence reaches server", waitFor(5000) { ev().lastOrNull { it.getString("ev") == "presence" }?.getJSONObject("d")?.getJSONArray("activities")?.length() == 3 })
    val ma = ev().last { it.getString("ev") == "presence" }.getJSONObject("d").getJSONArray("activities")
    val a0 = ma.getJSONObject(0); val a1 = ma.getJSONObject(1)
    check("custom #1: name/details/state/application_id/status_display_type/asset/timestamps",
        a0.getString("name") == "Zeta Test" && a0.getString("details") == "Строю замок" && a0.getString("state") == "2 из 4" &&
        a0.getString("application_id") == "111111111111111111" && a0.optInt("status_display_type", -1) == 2 &&
        a0.optJSONObject("assets")?.optString("large_image") == "123456789012345678" && a0.optJSONObject("timestamps")?.optLong("start") == c1.since, a0.toString())
    check("custom #2: type LISTENING (2), no status_display_type", a1.getInt("type") == 2 && !a1.has("status_display_type"), a1.toString())

    // 4. Switch to Desktop -> new IDENTIFY
    gw.changeProfile(desktop)
    check("Desktop re-identify", waitFor(8000) { ev().count { it.getString("ev") == "identify" } >= 2 })
    val p2 = ev().last { it.getString("ev") == "identify" }.getJSONObject("props")
    check("IDENTIFY desktop: os=Windows browser='Discord Client'", p2.getString("os") == "Windows" && p2.getString("browser") == "Discord Client", "$p2")
    val idp = ev().last { it.getString("ev") == "identify" }.optJSONObject("presence")
    check("IDENTIFY includes current presence (activity kept after mode switch)", idp?.toString()?.contains("Genshin Impact") == true, "$idp")
    check("READY again after switch", waitFor(5000) { l.readies.size >= 2 })

    // 5. Resumable close (4000) -> RESUME with session id
    control.send("close4000")
    check("RESUME after close 4000", waitFor(12000) { ev().any { it.getString("ev") == "resume" } })
    val r = ev().lastOrNull { it.getString("ev") == "resume" }
    check("RESUME uses latest session", r?.getString("session") == "sess2", "$r")

    // 6. op 7 reconnect -> resume again
    val resumes = ev().count { it.getString("ev") == "resume" }
    control.send("op7")
    check("RESUME after op 7", waitFor(12000) { ev().count { it.getString("ev") == "resume" } > resumes })

    // 7. Zombie connection (no heartbeat ACK) -> reconnect
    val conns = ev().count { it.getString("ev") == "connect" && !it.getString("path").startsWith("/control") }
    control.send("noack")
    check("zombie detected -> reconnect", waitFor(15000) { ev().count { it.getString("ev") == "connect" && !it.getString("path").startsWith("/control") } > conns })
    control.send("ack")
    check("connection healthy again", waitFor(15000) { l.states.lastOrNull() == "READY" }, "${l.states.takeLast(4)}")

    // 8. Session invalid (4009) -> fresh IDENTIFY
    val ids = ev().count { it.getString("ev") == "identify" }
    control.send("close4009")
    check("close 4009 -> new IDENTIFY", waitFor(15000) { ev().count { it.getString("ev") == "identify" } > ids })

    // 9. Stop
    gw.stop()
    check("stop -> IDLE", waitFor(3000) { l.states.lastOrNull() == "IDLE" })
    gw.shutdown()

    // 10. Bad token -> 4004, no retry loop
    val l2 = L()
    val gw2 = GatewayClient(http, l2, log, "ws://127.0.0.1:$port")
    val idsBefore = ev().count { it.getString("ev") == "identify" }
    gw2.start("bad", mobile, PresenceSnapshot.EMPTY)
    check("4004 -> onAuthFailed", waitFor(8000) { l2.authFails.contains(4004) }, "${l2.authFails}")
    Thread.sleep(4000)
    check("no reconnect after auth failure", ev().count { it.getString("ev") == "identify" } == idsBefore + 1)
    check("state FAILED after auth failure", l2.states.lastOrNull() == "FAILED", "${l2.states}")
    gw2.shutdown()

    // 11. JsonScan on a large READY-like payload
    val sb = StringBuilder("{\"t\":\"READY\",\"s\":1,\"op\":0,\"d\":{\"guilds\":[")
    repeat(20000) { i -> if (i > 0) sb.append(','); sb.append("{\"id\":\"$i\",\"name\":\"g\\\"}{$i\"}") }
    sb.append("],\"user\":{\"id\":\"1\",\"username\":\"big\"},\"session_id\":\"S\"}}")
    val text = sb.toString()
    val t0 = System.nanoTime()
    val f = JsonScan.fields(text)
    val d = f["d"]!!
    val df = JsonScan.fields(text, d.first, d.last + 1)
    val ms = (System.nanoTime() - t0) / 1e6
    check("JsonScan: top-level fields", JsonScan.raw(text, f["t"]) == "\"READY\"" && JsonScan.raw(text, f["op"]) == "0", "${f.keys}")
    check("JsonScan: nested session/user in ${text.length / 1024} KB in ${"%.1f".format(ms)} ms", JsonScan.raw(text, df["session_id"]) == "\"S\"" && JsonScan.raw(text, df["user"])?.contains("big") == true)

    control.close(1000, null)
    http.dispatcher.executorService.shutdown()
    println("\n$passes passed, $failures failed")
    exitProcess(if (failures == 0) 0 else 1)
}
