package app.zeta

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.os.Build
import app.zeta.core.ImageLoader
import app.zeta.core.Prefs
import app.zeta.detect.AssetResolver
import app.zeta.ui.kit.Anim
import app.zeta.ui.kit.Pal
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        AssetResolver.init(this)
        Pal.apply(this, Prefs.themeMode, Prefs.amoled)
        Anim.enabled = Prefs.animations
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL_PRESENCE, getString(R.string.channel_presence), NotificationManager.IMPORTANCE_LOW)
            ch.description = getString(R.string.channel_presence_desc)
            ch.setShowBadge(false)
            val alerts = NotificationChannel(CHANNEL_ALERTS, "Zeta — важные события", NotificationManager.IMPORTANCE_DEFAULT)
            getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(ch, alerts))
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) ImageLoader.trim()
    }

    companion object {
        const val CHANNEL_PRESENCE = "presence"
        const val CHANNEL_ALERTS = "alerts"
        lateinit var instance: App
            private set
        val http: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .connectionPool(ConnectionPool(2, 2, TimeUnit.MINUTES))
                .build()
        }
    }
}
