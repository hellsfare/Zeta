package app.zeta.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.Toast
import app.zeta.App
import app.zeta.core.AppLog
import app.zeta.core.Observable
import app.zeta.core.Prefs
import app.zeta.core.PresenceState
import app.zeta.gateway.ApiException
import app.zeta.gateway.DiscordApi
import app.zeta.service.PresenceService
import app.zeta.ui.kit.input
import app.zeta.ui.kit.dp
import kotlin.concurrent.thread

/** Account and presence on/off actions shared by several screens. */
object Auth {
    const val DISCLAIMER = "Это приложение подключается к Discord от имени вашего аккаунта (так же, как браузер или " +
        "официальный клиент) и меняет только ваш статус и активность.\n\n" +
        "• Discord официально не поддерживает сторонние клиенты для пользовательских аккаунтов. Использование " +
        "может нарушать Условия использования Discord; риск ограничения аккаунта несёте вы.\n" +
        "• Токен хранится только на устройстве в зашифрованном виде (Android Keystore) и отправляется только на discord.com.\n" +
        "• Никому не передавайте свой токен: он даёт полный доступ к аккаунту."

    fun startLogin(a: Activity) {
        if (Prefs.disclaimerAccepted) { a.startActivity(Intent(a, LoginActivity::class.java)); return }
        AlertDialog.Builder(a)
            .setTitle("Перед входом")
            .setMessage(DISCLAIMER)
            .setPositiveButton("Понимаю, продолжить") { _, _ ->
                Prefs.disclaimerAccepted = true
                a.startActivity(Intent(a, LoginActivity::class.java))
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    fun manualToken(a: Activity, onDone: (() -> Unit)? = null) {
        val field = a.input("Токен Discord", "", password = true)
        val box = android.widget.FrameLayout(a).apply { setPadding(a.dp(20), a.dp(8), a.dp(20), 0); addView(field) }
        val d = AlertDialog.Builder(a)
            .setTitle("Вход по токену")
            .setMessage("Вставьте токен своего аккаунта. Он будет проверен запросом к discord.com.")
            .setView(box)
            .setPositiveButton("Проверить и сохранить", null)
            .setNegativeButton("Отмена", null)
            .create()
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val t = field.text.toString().trim().removeSurrounding("\"")
                if (t.length < 30) { field.error = "Похоже, это не токен"; return@setOnClickListener }
                Prefs.disclaimerAccepted = true
                validateAndSave(a, t) { ok -> if (ok) { d.dismiss(); onDone?.invoke() } }
            }
        }
        d.show()
    }

    /** Checks the token against /users/@me, then stores it (encrypted) together with the profile. */
    fun validateAndSave(a: Activity, token: String, done: (Boolean) -> Unit) {
        Toast.makeText(a, "Проверяю токен…", Toast.LENGTH_SHORT).show()
        thread(name = "zeta-auth") {
            val result = try { Result.success(DiscordApi(App.http).fetchMe(token)) } catch (e: Exception) { Result.failure(e) }
            Observable.main.post {
                result.onSuccess { user ->
                    Prefs.token = token
                    Prefs.user = user
                    AppLog.i("Signed in as ${user.username}")
                    Toast.makeText(a, "Вход выполнен: ${user.displayName}", Toast.LENGTH_SHORT).show()
                    done(true)
                }.onFailure { e ->
                    val msg = if (e is ApiException && e.code == 401) "Токен недействителен" else "Ошибка сети: ${e.message}"
                    Toast.makeText(a, msg, Toast.LENGTH_LONG).show()
                    done(false)
                }
            }
        }
    }

    fun logout(a: Activity) {
        AlertDialog.Builder(a)
            .setTitle("Выйти из аккаунта?")
            .setMessage("Трансляция статуса будет остановлена, токен удалён с устройства.")
            .setPositiveButton("Выйти") { _, _ ->
                setPresence(a, false)
                Prefs.token = null
                try {
                    CookieManager.getInstance().removeAllCookies(null)
                    WebStorage.getInstance().deleteAllData()
                } catch (_: Exception) {}
                AppLog.i("Signed out")
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    /** Turns the presence session on/off. Returns the resulting state. */
    fun setPresence(a: Activity, on: Boolean): Boolean {
        if (on) {
            if (!Prefs.hasToken) { startLogin(a); return false }
            Prefs.presenceEnabled = true
            if (!PresenceService.start(a)) {
                Prefs.presenceEnabled = false
                Toast.makeText(a, "Android не разрешил запустить сервис. Откройте приложение и попробуйте снова.", Toast.LENGTH_LONG).show()
                return false
            }
            return true
        }
        Prefs.presenceEnabled = false
        PresenceService.stop(a)
        return false
    }

    fun ensureServiceState(a: Activity) {
        if (Prefs.presenceEnabled && Prefs.hasToken && !PresenceState.serviceRunning.value) PresenceService.start(a)
    }
}
