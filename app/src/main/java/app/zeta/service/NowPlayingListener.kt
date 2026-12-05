package app.zeta.service

import android.service.notification.NotificationListenerService
import app.zeta.core.AppLog

/**
 * Holds the notification-listener access Android requires before an app may read another app's
 * MediaSession. Zeta reads only the player's metadata; notification text is never touched.
 */
class NowPlayingListener : NotificationListenerService() {
    override fun onListenerConnected() {
        AppLog.i("Now-playing access granted")
    }

    override fun onListenerDisconnected() {
        AppLog.w("Now-playing access revoked")
    }
}
