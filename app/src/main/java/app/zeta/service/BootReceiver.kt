package app.zeta.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.zeta.core.AppLog
import app.zeta.core.Prefs

/** Restores the presence session after reboot / app update if the user left it enabled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Prefs.presenceEnabled && Prefs.startOnBoot && Prefs.hasToken) {
            AppLog.i("Auto-start after $action")
            PresenceService.start(context)
        }
    }
}
