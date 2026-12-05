package app.zeta.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import app.zeta.App
import app.zeta.R
import app.zeta.core.AppLog
import app.zeta.core.ConnInfo
import app.zeta.core.CustomRpc
import app.zeta.core.ForegroundInfo
import app.zeta.core.NowPlaying
import app.zeta.core.Prefs
import app.zeta.core.PresenceState
import app.zeta.detect.AppCatalog
import app.zeta.detect.AssetResolver
import app.zeta.detect.ForegroundDetector
import app.zeta.gateway.ActivitySpec
import app.zeta.gateway.ActivityType
import app.zeta.gateway.GatewayClient
import app.zeta.gateway.GatewayUser
import app.zeta.gateway.PresenceSnapshot
import app.zeta.ui.MainActivity
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Foreground service that owns the Discord session. It polls the foreground app only while the
 * screen is on, sends presence updates only when something actually changed, and uses one thread.
 */
class PresenceService : Service() {
    private lateinit var engine: ScheduledExecutorService
    private var gateway: GatewayClient? = null
    private var currentToken: String? = null
    private lateinit var detector: ForegroundDetector
    private var fg: ForegroundDetector.Result? = null
    private var pollFuture: ScheduledFuture<*>? = null
    private var npFuture: ScheduledFuture<*>? = null
    @Volatile private var screenOn = true
    private var unsubPrefs: (() -> Unit)? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var lastNotif = ""
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> engine.execute {
                    screenOn = false
                    pollFuture?.cancel(false); pollFuture = null
                    if (Prefs.clearOnScreenOff && fg != null) { fg = null; recompute() }
                }
                Intent.ACTION_SCREEN_ON -> engine.execute { screenOn = true; schedulePoll(500) }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startInForeground(buildNotification("Запуск…", null))
        PresenceState.serviceRunning.set(true)
        DeviceTileService.requestUpdate(this)
        engine = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "zeta-engine").apply { isDaemon = true } }
        detector = ForegroundDetector(this)
        screenOn = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive
        val filter = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(screenReceiver, filter)
        receiverRegistered = true
        try {
            val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { gateway?.onNetworkAvailable() }
            }
            cm.registerDefaultNetworkCallback(cb)
            netCallback = cb
        } catch (e: Exception) { AppLog.w("Network callback unavailable: ${e.message}") }
        unsubPrefs = Prefs.addListener { key -> if (!engine.isShutdown) engine.execute { onPref(key) } }
        AppCatalog.ensureLoaded(this)
        engine.execute {
            startGateway()
            recompute()
            schedulePoll(0)
            scheduleNowPlaying(0)
        }
        AppLog.i("Presence service started (${Prefs.deviceMode.title})")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                Prefs.presenceEnabled = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_MODE -> Prefs.deviceMode = Prefs.deviceMode.other()
        }
        if (!Prefs.presenceEnabled || !Prefs.hasToken) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unsubPrefs?.invoke()
        if (receiverRegistered) try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        netCallback?.let { try { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } catch (_: Exception) {} }
        gateway?.shutdown(); gateway = null
        engine.shutdownNow()
        PresenceState.serviceRunning.set(false)
        PresenceState.conn.set(ConnInfo(GatewayClient.State.IDLE, null))
        PresenceState.activities.set(emptyList())
        PresenceState.foreground.set(null)
        PresenceState.nowPlaying.set(null)
        DeviceTileService.requestUpdate(this)
        AppLog.i("Presence service stopped")
        super.onDestroy()
    }

    // ------------------------------------------------------------------ gateway

    private val gwListener = object : GatewayClient.Listener {
        override fun onState(state: GatewayClient.State, detail: String?) {
            PresenceState.conn.set(ConnInfo(state, detail))
            if (!engine.isShutdown) engine.execute { updateNotification() }
        }
        override fun onReady(user: GatewayUser) { Prefs.user = user }
        override fun onAuthFailed(code: Int, reason: String) {
            AppLog.e("Discord rejected the token ($code). Please sign in again.")
            notifyAlert("Требуется повторный вход", "Discord отклонил токен. Откройте приложение и войдите снова.")
            Prefs.presenceEnabled = false
            Observable_main { stopSelf() }
        }
    }

    private fun Observable_main(block: () -> Unit) = app.zeta.core.Observable.main.post(block)

    private fun startGateway() {
        val token = Prefs.token
        if (token.isNullOrBlank()) {
            AppLog.w("No token — stopping service")
            Observable_main { stopSelf() }
            return
        }
        currentToken = token
        val gw = gateway ?: GatewayClient(App.http, gwListener, AppLog).also { gateway = it }
        gw.start(token, Prefs.deviceMode.profile(), buildPresence())
    }

    private fun onPref(key: String) {
        when (key) {
            Prefs.K_DEVICE -> {
                gateway?.changeProfile(Prefs.deviceMode.profile())
                updateNotification(force = true)
                DeviceTileService.requestUpdate(this)
            }
            Prefs.K_TOKEN -> {
                val t = Prefs.token
                if (t.isNullOrBlank()) { Observable_main { stopSelf() }; return }
                if (t != currentToken) { gateway?.shutdown(); gateway = null; startGateway() }
            }
            Prefs.K_PRESENCE -> if (!Prefs.presenceEnabled) Observable_main { stopSelf() }
            Prefs.K_USER, Prefs.K_DISCLAIMER, Prefs.K_AMOLED, Prefs.K_THEME, Prefs.K_ANIM, Prefs.K_BOOT -> Unit
            Prefs.K_INTERVAL, Prefs.K_DETECTION, Prefs.K_ACTIVITY -> { schedulePoll(0); recompute() }
            Prefs.K_NOWPLAYING -> { PresenceState.nowPlaying.set(null); scheduleNowPlaying(0); recompute() }
            else -> recompute()
        }
    }

    // ------------------------------------------------------------------ presence building

    private val reResolve: () -> Unit = { if (!engine.isShutdown) engine.execute { recompute() } }

    private fun buildPresence(): PresenceSnapshot {
        val appId = Prefs.applicationId.trim().ifEmpty { null }
        val acts = ArrayList<ActivitySpec>(Prefs.MAX_CUSTOM_SENT + 1)
        val detected = detectedActivity(appId)
        if (Prefs.activityEnabled) {
            Prefs.activeCustom().forEach { c -> customActivity(c, appId)?.let { acts += it } }
            detected?.let { acts += it }
            if (Prefs.nowPlayingEnabled) nowPlayingActivity(appId)?.let { acts += it }
        }
        PresenceState.activities.set(acts)
        return PresenceSnapshot(Prefs.onlineStatus.key, acts)
    }

    private fun detectedActivity(appId: String?): ActivitySpec? {
        val r = fg
        if (r == null || !Prefs.detectionEnabled) { PresenceState.foreground.set(null); return null }
        val label = AppCatalog.label(this, r.pkg)
        val game = AppCatalog.isGame(this, r.pkg)
        val (shown, reason) = AppCatalog.displayDecision(this, r.pkg)
        PresenceState.foreground.set(ForegroundInfo(r.pkg, label, r.since, game, shown, reason))
        if (!shown) return null
        val large = if (Prefs.showIcons && appId != null) AssetResolver.forPackage(r.pkg, reResolve) else null
        return ActivitySpec(
            name = label,
            type = if (game) Prefs.gameType else Prefs.appType,
            startMs = r.since,
            largeImage = large,
            largeText = if (large != null) label else null,
            applicationId = appId,
            localPackage = r.pkg,
        )
    }

    private fun customActivity(c: CustomRpc, globalAppId: String?): ActivitySpec? {
        if (c.name.isBlank()) return null
        val appId = c.effectiveAppId(globalAppId.orEmpty()).ifEmpty { null }
        val large = c.largeImage.takeIf { it.isNotBlank() }?.let { AssetResolver.forImage(it, appId, reResolve) }
        val small = c.smallImage.takeIf { it.isNotBlank() }?.let { AssetResolver.forImage(it, appId, reResolve) }
        return ActivitySpec(
            name = c.name,
            type = c.type,
            details = c.details,
            state = c.state,
            startMs = if (c.timerMode == 1) c.since else null,
            largeImage = large,
            largeText = c.largeText.takeIf { large != null },
            smallImage = small,
            smallText = c.smallText.takeIf { small != null },
            applicationId = appId,
            buttons = c.buttons(),
            statusDisplayType = c.statusDisplay.takeIf { it in 1..2 },
            localLargeUrl = CustomRpc.previewUrl(c.largeImage, appId.orEmpty()),
            localSmallUrl = CustomRpc.previewUrl(c.smallImage, appId.orEmpty()),
            isCustom = true,
            localId = c.id,
        )
    }

    private fun recompute() {
        val p = buildPresence()
        gateway?.updatePresence(p)
        updateNotification()
    }

    // ------------------------------------------------------------------ now playing

    /** Re-reads the active media session every 10 s while the feature is on. */
    private fun scheduleNowPlaying(delayMs: Long) {
        npFuture?.cancel(false); npFuture = null
        if (!Prefs.nowPlayingEnabled) return
        npFuture = engine.schedule({ pollNowPlaying() }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun pollNowPlaying() {
        val t = if (Prefs.nowPlayingEnabled) NowPlaying.current(this) else null
        if (t != PresenceState.nowPlaying.value) {
            PresenceState.nowPlaying.set(t)
            recompute()
        }
        scheduleNowPlaying(10_000L)
    }

    private fun nowPlayingActivity(appId: String?): ActivitySpec? {
        val t = PresenceState.nowPlaying.value ?: return null
        if (t.title.isBlank()) return null
        return ActivitySpec(
            name = AppCatalog.label(this, t.pkg).ifBlank { "Telegram" },
            type = ActivityType.LISTENING,
            details = t.title,
            state = t.artist ?: t.album,
            startMs = t.startMs,
            applicationId = appId,
        )
    }

    // ------------------------------------------------------------------ detection loop

    private fun schedulePoll(delayMs: Long) {
        pollFuture?.cancel(false); pollFuture = null
        val perm = ForegroundDetector.hasPermission(this)
        PresenceState.usagePermission.set(perm)
        val active = Prefs.detectionEnabled && Prefs.activityEnabled && perm
        if (!active && fg != null) { fg = null; detector.reset(); recompute() }
        if (!active || !screenOn) return
        pollFuture = engine.schedule({ poll() }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun poll() {
        try {
            val r = detector.poll()
            val next = when {
                r == null -> null
                AppCatalog.isTransparent(this, r.pkg) -> fg
                AppCatalog.isHome(r.pkg) -> null
                else -> r
            }
            if (next?.pkg != fg?.pkg) {
                fg = next
                AppLog.i("Foreground app: ${next?.pkg ?: "none"}")
                recompute()
            }
        } catch (e: Exception) {
            AppLog.e("Detection error: ${e.message}")
        }
        schedulePoll(Prefs.pollIntervalSec.coerceIn(2, 120) * 1000L)
    }

    // ------------------------------------------------------------------ notification

    private fun startInForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, n)
    }

    private fun updateNotification(force: Boolean = false) {
        val conn = PresenceState.conn.value
        val title = "${Prefs.deviceMode.title} · ${conn.title}"
        val acts = PresenceState.activities.value
        val text = if (acts.isEmpty()) "Нет активности" else acts.joinToString(" • ") { "${CustomRpc.typeTitle(it.type)}: ${it.name}" }
        val sig = title + text + Prefs.deviceMode
        if (!force && sig == lastNotif) return
        lastNotif = sig
        try {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, buildNotification(title, text))
        } catch (e: Exception) { AppLog.w("Notification update failed: ${e.message}") }
    }

    private fun servicePi(action: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, PresenceService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun buildNotification(title: String, text: String?): Notification {
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, App.CHANNEL_PRESENCE)
                else @Suppress("DEPRECATION") Notification.Builder(this)
        val other = Prefs.deviceMode.other()
        b.setSmallIcon(R.drawable.ic_zeta_mark)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setColor(0xFF000000.toInt())
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(Notification.Action.Builder(
                Icon.createWithResource(this, if (other == app.zeta.core.DeviceMode.MOBILE) R.drawable.ic_smartphone else R.drawable.ic_desktop_windows),
                "Режим: ${other.title}", servicePi(ACTION_TOGGLE_MODE, 1)).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_close),
                "Остановить", servicePi(ACTION_STOP, 2)).build())
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build()
    }

    private fun notifyAlert(title: String, text: String) {
        try {
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, App.CHANNEL_ALERTS)
                    else @Suppress("DEPRECATION") Notification.Builder(this)
            b.setSmallIcon(R.drawable.ic_zeta_mark).setContentTitle(title).setContentText(text).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ALERT_ID, b.build())
        } catch (_: Exception) {}
    }

    companion object {
        const val ACTION_STOP = "app.zeta.STOP"
        const val ACTION_TOGGLE_MODE = "app.zeta.TOGGLE_MODE"
        private const val NOTIF_ID = 1001
        private const val ALERT_ID = 1002

        /** Starts the service; returns false if Android refused (e.g. background start restrictions). */
        fun start(ctx: Context): Boolean = try {
            val i = Intent(ctx, PresenceService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            true
        } catch (e: Exception) {
            AppLog.e("Can't start presence service: ${e.javaClass.simpleName} ${e.message}")
            false
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, PresenceService::class.java))
        }
    }
}
