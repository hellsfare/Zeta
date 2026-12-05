package app.zeta.core

import app.zeta.gateway.ActivitySpec
import app.zeta.gateway.GatewayClient

data class ConnInfo(val state: GatewayClient.State, val detail: String?) {
    val title: String get() = when (state) {
        GatewayClient.State.IDLE -> "Отключено"
        GatewayClient.State.CONNECTING -> "Подключение…"
        GatewayClient.State.IDENTIFYING -> "Авторизация…"
        GatewayClient.State.READY -> "Подключено"
        GatewayClient.State.RECONNECTING -> "Переподключение" + (detail?.let { " $it" } ?: "…")
        GatewayClient.State.FAILED -> detail ?: "Ошибка подключения"
    }
}

/** What the detector currently sees and whether it is being broadcast. */
data class ForegroundInfo(
    val pkg: String,
    val label: String,
    val since: Long,
    val isGame: Boolean,
    val shown: Boolean,
    val reason: String,
)

/** Process-wide live state shared between the presence service and the UI. */
object PresenceState {
    val serviceRunning = Observable(false)
    val conn = Observable(ConnInfo(GatewayClient.State.IDLE, null))
    val foreground = Observable<ForegroundInfo?>(null)
    val activities = Observable<List<ActivitySpec>>(emptyList())
    val usagePermission = Observable(false)
    val nowPlaying = Observable<Track?>(null)
}
