package app.zeta.service

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.zeta.R
import app.zeta.core.DeviceMode
import app.zeta.core.Prefs
import app.zeta.core.PresenceState

/** Quick Settings tile: one tap switches Mobile <-> Desktop. A running session re-identifies automatically. */
class DeviceTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        update()
    }

    override fun onClick() {
        super.onClick()
        Prefs.deviceMode = Prefs.deviceMode.other()
        update()
    }

    private fun update() {
        val t = qsTile ?: return
        val m = Prefs.deviceMode
        t.label = "Discord: ${m.title}"
        t.icon = Icon.createWithResource(this, if (m == DeviceMode.MOBILE) R.drawable.ic_smartphone else R.drawable.ic_desktop_windows)
        t.state = if (m == DeviceMode.DESKTOP) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            t.subtitle = if (PresenceState.serviceRunning.value) "сессия активна" else "трансляция выкл."
        }
        t.updateTile()
    }

    companion object {
        fun requestUpdate(ctx: Context) {
            try { requestListeningState(ctx, ComponentName(ctx, DeviceTileService::class.java)) } catch (_: Exception) {}
        }
    }
}
