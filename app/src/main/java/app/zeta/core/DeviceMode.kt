package app.zeta.core

import android.os.Build
import app.zeta.gateway.ClientProfile
import java.util.Locale

/** How Discord should classify this session. The value is read by Discord only when a session identifies. */
enum class DeviceMode(val key: String, val title: String) {
    MOBILE("mobile", "Mobile"),
    DESKTOP("desktop", "Desktop");

    fun profile(): ClientProfile {
        val locale = Locale.getDefault().toLanguageTag()
        val ua = System.getProperty("http.agent") ?: "Dalvik/2.1.0 (Linux; Android ${Build.VERSION.RELEASE})"
        return when (this) {
            MOBILE -> ClientProfile(
                os = "Android",
                browser = "Discord Android",
                device = Build.MODEL ?: "Android",
                osVersion = Build.VERSION.RELEASE ?: "",
                locale = locale,
                userAgent = ua,
            )
            DESKTOP -> ClientProfile(
                os = "Windows",
                browser = "Discord Client",
                device = "",
                osVersion = "10.0.22631",
                locale = locale,
                userAgent = ua,
            )
        }
    }

    fun other() = if (this == MOBILE) DESKTOP else MOBILE

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: DESKTOP
    }
}

enum class OnlineStatus(val key: String, val title: String, val color: Int) {
    ONLINE("online", "В сети", 0xFF23A55A.toInt()),
    IDLE("idle", "Не активен", 0xFFF0B232.toInt()),
    DND("dnd", "Не беспокоить", 0xFFF23F43.toInt()),
    INVISIBLE("invisible", "Невидимый", 0xFF80848E.toInt());

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: ONLINE
    }
}
