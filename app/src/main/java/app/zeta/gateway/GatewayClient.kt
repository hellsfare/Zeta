package app.zeta.gateway

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import kotlin.random.Random

/**
 * A single Discord gateway session: HELLO -> IDENTIFY/RESUME -> heartbeats -> presence updates.
 * Uses zlib-stream transport compression (less traffic, less battery). All mutable state is confined
 * to one scheduler thread, so no locks are needed.
 */
class GatewayClient(
    private val http: OkHttpClient,
    private val listener: Listener,
    private val log: GwLog,
    private val gatewayBase: String = "wss://gateway.discord.gg",
    private val minPresenceIntervalMs: Long = 4_500,
) {
    enum class State { IDLE, CONNECTING, IDENTIFYING, READY, RECONNECTING, FAILED }

    interface Listener {
        fun onState(state: State, detail: String?)
        fun onReady(user: GatewayUser)
        fun onAuthFailed(code: Int, reason: String)
        fun onPresenceSent(presence: PresenceSnapshot) {}
    }

    private val exec = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "zeta-gateway").apply { isDaemon = true } }

    private var token = ""
    private var profile: ClientProfile? = null
    private var presence = PresenceSnapshot.EMPTY
    private var sentPresence: String? = null
    private var lastPresenceAt = 0L
    private var presenceFuture: ScheduledFuture<*>? = null

    private var ws: WebSocket? = null
    private var gen = 0
    private var running = false
    private var pendingResume = false
    private var seq: Long? = null
    private var sessionId: String? = null
    private var resumeUrl: String? = null
    private var heartbeatFuture: ScheduledFuture<*>? = null
    private var reconnectFuture: ScheduledFuture<*>? = null
    private var acked = true
    private var attempts = 0
    private var state = State.IDLE
    private var stateDetail: String? = null
    private var inflater = Inflater()
    private val zbuf = ByteArrayOutputStream()
    private val chunk = ByteArray(32 * 1024)

    // ---------------------------------------------------------------- public API (thread-safe)

    fun start(token: String, profile: ClientProfile, presence: PresenceSnapshot) = post {
        this.token = token
        this.profile = profile
        this.presence = presence
        if (running && (ws != null || reconnectFuture != null)) return@post
        running = true
        attempts = 0
        connect(resume = false)
    }

    fun stop() = post {
        running = false
        reconnectFuture?.cancel(false); reconnectFuture = null
        teardown(resumable = false, reason = "stopped")
        clearSession()
        setState(State.IDLE, null)
    }

    /** Stops and releases the worker thread. The instance can't be reused afterwards. */
    fun shutdown() {
        stop()
        exec.execute { inflater.end() }
        exec.shutdown()
    }

    /** Device type changed: Discord only reads client properties at IDENTIFY, so start a fresh session. */
    fun changeProfile(profile: ClientProfile) = post {
        if (this.profile == profile) return@post
        this.profile = profile
        if (!running) return@post
        log.log('I', "Client profile changed to ${profile.browser}; re-identifying")
        reconnectFuture?.cancel(false); reconnectFuture = null
        teardown(resumable = false, reason = "profile change")
        clearSession()
        attempts = 0
        connect(resume = false)
    }

    fun updatePresence(p: PresenceSnapshot) = post {
        presence = p
        schedulePresence()
    }

    fun onNetworkAvailable() = post {
        if (running && ws == null) {
            reconnectFuture?.cancel(false); reconnectFuture = null
            log.log('I', "Network available, reconnecting now")
            connect(resume = sessionId != null)
        }
    }

    // ---------------------------------------------------------------- internals

    private fun post(block: () -> Unit) {
        if (exec.isShutdown) return
        exec.execute {
            try { block() } catch (t: Throwable) { log.log('E', "gateway: ${t.javaClass.simpleName}: ${t.message}") }
        }
    }

    private fun setState(s: State, detail: String?) {
        if (s == state && detail == stateDetail) return
        state = s; stateDetail = detail
        listener.onState(s, detail)
    }

    private fun clearSession() {
        sessionId = null; resumeUrl = null; seq = null
    }

    private fun connect(resume: Boolean) {
        reconnectFuture = null
        val p = profile ?: return
        val base = if (resume && resumeUrl != null) resumeUrl!! else gatewayBase
        val url = base.trimEnd('/') + "/?v=10&encoding=json&compress=zlib-stream"
        gen++
        val myGen = gen
        inflater.end(); inflater = Inflater(); zbuf.reset()
        acked = true
        pendingResume = resume && sessionId != null
        setState(if (attempts > 0) State.RECONNECTING else State.CONNECTING, null)
        log.log('I', "Connecting (${if (pendingResume) "resume" else "identify"}) as ${p.browser}")
        val req = Request.Builder().url(url).header("User-Agent", p.userAgent).build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val data = bytes.toByteArray()
                post { if (myGen == gen) onBinary(data) }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                post { if (myGen == gen) handle(text) }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code.coerceIn(1000, 4999).let { if (it in 1004..1006 || it == 1015) 1000 else it }, null)
                post { if (myGen == gen) onClosed(code, reason) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                post { if (myGen == gen) onClosed(-1, t.message ?: t.javaClass.simpleName) }
            }
        })
    }

    /** Closes the current socket. A non-1000 close code keeps the session resumable on Discord's side. */
    private fun teardown(resumable: Boolean, reason: String) {
        gen++
        heartbeatFuture?.cancel(false); heartbeatFuture = null
        presenceFuture?.cancel(false); presenceFuture = null
        ws?.let { try { it.close(if (resumable) 4000 else 1000, reason.take(100)) } catch (_: Exception) { it.cancel() } }
        ws = null
        sentPresence = null
    }

    private fun onBinary(data: ByteArray) {
        zbuf.write(data)
        val n = zbuf.size()
        if (n < 4) return
        val arr = zbuf.toByteArray()
        if (!(arr[n - 4] == 0.toByte() && arr[n - 3] == 0.toByte() && arr[n - 2] == 0xFF.toByte() && arr[n - 1] == 0xFF.toByte())) return
        zbuf.reset()
        val out = ByteArrayOutputStream(maxOf(1024, n * 3))
        try {
            inflater.setInput(arr)
            while (true) {
                val r = inflater.inflate(chunk)
                if (r <= 0) break
                out.write(chunk, 0, r)
            }
        } catch (e: DataFormatException) {
            log.log('E', "Corrupt zlib stream, reconnecting")
            reconnect(resume = true)
            return
        }
        handle(out.toString("UTF-8"))
    }

    private fun handle(text: String) {
        val f = JsonScan.fields(text)
        val op = JsonScan.raw(text, f["op"])?.toIntOrNull() ?: return
        JsonScan.raw(text, f["s"])?.toLongOrNull()?.let { seq = it }
        when (op) {
            10 -> {
                val d = JSONObject(JsonScan.raw(text, f["d"]) ?: "{}")
                startHeartbeat(d.optLong("heartbeat_interval", 41_250L))
                if (pendingResume && sessionId != null) sendResume() else sendIdentify()
            }
            11 -> acked = true
            1 -> sendHeartbeat()
            7 -> { log.log('I', "Server asked to reconnect"); reconnect(resume = true) }
            9 -> {
                val resumable = JsonScan.raw(text, f["d"]) == "true"
                log.log('W', "Invalid session (resumable=$resumable)")
                if (!resumable) clearSession()
                teardown(resumable = resumable, reason = "invalid session")
                scheduleReconnect(1_000L + Random.nextLong(4_000L))
            }
            0 -> dispatch(JsonScan.unquote(JsonScan.raw(text, f["t"])), text, f["d"])
        }
    }

    private fun dispatch(type: String?, text: String, dRange: IntRange?) {
        when (type) {
            "READY" -> {
                if (dRange == null) return
                val d = JsonScan.fields(text, dRange.first, dRange.last + 1)
                sessionId = JsonScan.unquote(JsonScan.raw(text, d["session_id"]))
                resumeUrl = JsonScan.unquote(JsonScan.raw(text, d["resume_gateway_url"]))
                attempts = 0
                setState(State.READY, null)
                JsonScan.raw(text, d["user"])?.let {
                    try { listener.onReady(GatewayUser.fromJson(JSONObject(it))) } catch (e: Exception) { log.log('W', "READY user parse: ${e.message}") }
                }
                log.log('I', "READY, session established")
                schedulePresence()
            }
            "RESUMED" -> {
                attempts = 0
                setState(State.READY, null)
                log.log('I', "Session resumed")
                sentPresence = null
                schedulePresence()
            }
        }
    }

    private fun startHeartbeat(intervalMs: Long) {
        heartbeatFuture?.cancel(false)
        val first = (intervalMs * Random.nextDouble(0.1, 1.0)).toLong()
        heartbeatFuture = exec.scheduleAtFixedRate({
            try { beat() } catch (t: Throwable) { log.log('E', "heartbeat: ${t.message}") }
        }, first, intervalMs, TimeUnit.MILLISECONDS)
    }

    private fun beat() {
        if (!acked) {
            log.log('W', "Heartbeat not acknowledged (zombie connection), reconnecting")
            reconnect(resume = true)
            return
        }
        acked = false
        sendHeartbeat()
    }

    private fun sendHeartbeat() {
        send(JSONObject().put("op", 1).put("d", seq ?: JSONObject.NULL).toString())
    }

    private fun sendIdentify() {
        val p = profile ?: return
        val d = JSONObject()
            .put("token", token)
            .put("properties", p.toJson())
            .put("presence", presence.toJson())
            .put("compress", false)
        setState(State.IDENTIFYING, null)
        if (send(JSONObject().put("op", 2).put("d", d).toString())) {
            sentPresence = presence.wireString()
            lastPresenceAt = System.currentTimeMillis()
            listener.onPresenceSent(presence)
        }
    }

    private fun sendResume() {
        setState(State.IDENTIFYING, "resume")
        send(JSONObject().put("op", 6).put("d", JSONObject()
            .put("token", token).put("session_id", sessionId).put("seq", seq ?: JSONObject.NULL)).toString())
    }

    private fun schedulePresence() {
        if (state != State.READY) return
        if (presence.wireString() == sentPresence) return
        val wait = (lastPresenceAt + minPresenceIntervalMs - System.currentTimeMillis()).coerceAtLeast(0L)
        presenceFuture?.cancel(false)
        presenceFuture = exec.schedule({
            try { sendPresenceNow() } catch (t: Throwable) { log.log('E', "presence: ${t.message}") }
        }, wait, TimeUnit.MILLISECONDS)
    }

    private fun sendPresenceNow() {
        if (state != State.READY) return
        val wire = presence.wireString()
        if (wire == sentPresence) return
        if (send("{\"op\":3,\"d\":$wire}")) {
            sentPresence = wire
            lastPresenceAt = System.currentTimeMillis()
            listener.onPresenceSent(presence)
            log.log('I', "Presence updated: ${presence.status}, ${presence.activities.size} activit${if (presence.activities.size == 1) "y" else "ies"}")
        }
    }

    private fun send(text: String): Boolean = ws?.send(text) ?: false

    private fun reconnect(resume: Boolean) {
        teardown(resumable = resume, reason = "reconnect")
        if (!resume) clearSession()
        if (running) connect(resume)
    }

    private fun onClosed(code: Int, reason: String) {
        ws = null
        heartbeatFuture?.cancel(false); heartbeatFuture = null
        presenceFuture?.cancel(false); presenceFuture = null
        sentPresence = null
        log.log('W', "Gateway closed: code=$code ${reason.take(120)}")
        when (code) {
            4004 -> {
                running = false
                clearSession()
                setState(State.FAILED, "Токен недействителен (4004)")
                listener.onAuthFailed(code, reason)
                return
            }
            4010, 4011, 4012, 4013, 4014 -> {
                running = false
                clearSession()
                setState(State.FAILED, "Отклонено Discord (код $code)")
                return
            }
            4007, 4009 -> clearSession()
        }
        if (running) {
            val delay = (1_000L shl attempts.coerceAtMost(6)).coerceAtMost(60_000L) + Random.nextLong(1_000L)
            scheduleReconnect(delay)
        } else {
            setState(State.IDLE, null)
        }
    }

    private fun scheduleReconnect(delayMs: Long) {
        if (!running) return
        reconnectFuture?.cancel(false)
        attempts++
        setState(State.RECONNECTING, "через ${delayMs / 1000} с")
        reconnectFuture = exec.schedule({
            try { if (running && ws == null) connect(resume = sessionId != null) } catch (t: Throwable) { log.log('E', "reconnect: ${t.message}") }
        }, delayMs, TimeUnit.MILLISECONDS)
    }
}
