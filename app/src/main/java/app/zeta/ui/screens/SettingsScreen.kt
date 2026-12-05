package app.zeta.ui.screens

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.zeta.R
import app.zeta.core.AppLog
import app.zeta.core.ImageLoader
import app.zeta.core.Prefs
import app.zeta.detect.AssetResolver
import app.zeta.ui.Auth
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.*

class SettingsScreen(host: MainActivity) : Screen(host) {
    override val title = "Settings"
    override val subtitle = "Аккаунт, система и внешний вид"

    private lateinit var batteryRow: LinearLayout
    private lateinit var notifRow: LinearLayout
    private lateinit var accountBox: LinearLayout

    override fun create(): View {
        val c = ctx.vbox()

        // --- account
        c.addView(ctx.sectionLabel("Аккаунт"))
        accountBox = ctx.card(12)
        c.addView(accountBox)
        renderAccount()

        // --- application id
        c.addView(ctx.sectionLabel("Discord Application ID"))
        val app = ctx.card()
        app.addView(ctx.text("Официальный способ привязать активность к приложению Discord: его ID нужен для картинок (ассеты приложения, ссылки, загрузка из галереи). " +
            "Создайте приложение на discord.com/developers/applications и скопируйте Application ID. У каждой активности можно задать свой ID.", 13f, Pal.muted), lp().margins(0, 0, 0, ctx.dp(10)))
        val idField = ctx.input("Например: 1234567890123456789", Prefs.applicationId, maxLen = 20).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        app.addView(idField)
        val idRow = ctx.hbox()
        idRow.addView(ctx.button("Сохранить", BtnStyle.PRIMARY, R.drawable.ic_check) {
            val v = idField.text.toString().trim()
            when {
                v.isEmpty() -> { Prefs.applicationId = ""; AssetResolver.clearCache(); Toast.makeText(ctx, "Application ID удалён", Toast.LENGTH_SHORT).show() }
                !Regex("^\\d{17,20}$").matches(v) -> idField.error = "ID — это 17–20 цифр"
                else -> { if (v != Prefs.applicationId) AssetResolver.clearCache(); Prefs.applicationId = v; Toast.makeText(ctx, "Сохранено", Toast.LENGTH_SHORT).show() }
            }
        }, LinearLayout.LayoutParams(0, WRAP, 1f).margins(0, 0, ctx.dp(8), 0))
        idRow.addView(ctx.button("Портал", BtnStyle.SECONDARY, R.drawable.ic_open_in_new) {
            open("https://discord.com/developers/applications")
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        app.addView(idRow)
        c.addView(app)

        // --- background work
        c.addView(ctx.sectionLabel("Работа в фоне"))
        val bg = ctx.card(12)
        bg.addView(ToggleRow(ctx, R.drawable.ic_refresh, "Запуск после перезагрузки", "Восстанавливать трансляцию после включения телефона", Prefs.startOnBoot) { Prefs.startOnBoot = it })
        bg.addView(ctx.divider())
        batteryRow = ctx.navRow(R.drawable.ic_battery_saver, "Оптимизация батареи", "") { openBattery() }
        bg.addView(batteryRow)
        bg.addView(ctx.divider())
        notifRow = ctx.navRow(R.drawable.ic_notifications, "Уведомления", "") { openNotifications() }
        bg.addView(notifRow)
        bg.addView(ctx.text("На POCO/Xiaomi (HyperOS) дополнительно: Настройки → Приложения → Zeta → Автозапуск — включить, Контроль активности — «Нет ограничений».", 12f, Pal.muted),
            lp().margins(0, ctx.dp(8), 0, ctx.dp(4)))
        c.addView(bg)

        // --- appearance
        c.addView(ctx.sectionLabel("Внешний вид"))
        val look = ctx.card(12)
        look.addView(ctx.text("Тема", 13f, Pal.muted, bold = true), lp().margins(ctx.dp(4), ctx.dp(4), 0, ctx.dp(8)))
        val modes = ThemeMode.entries
        look.addView(Segmented(ctx, modes.map { it.title }, modes.indexOf(Prefs.themeMode)) { i ->
            if (Prefs.themeMode != modes[i]) { Prefs.themeMode = modes[i]; Observable_post { host.applyTheme() } }
        }, lp().margins(0, 0, 0, ctx.dp(6)))
        look.addView(ctx.divider())
        look.addView(ToggleRow(ctx, R.drawable.ic_visibility, "Чистый чёрный", "В тёмной теме — фон #000 для OLED-экранов", Prefs.amoled) { on ->
            Prefs.amoled = on
            Observable_post { host.applyTheme() }
        })
        look.addView(ctx.divider())
        look.addView(ToggleRow(ctx, R.drawable.ic_bolt, "Анимации интерфейса", "Плавные переходы и эффекты", Prefs.animations) { on -> Prefs.animations = on; Anim.enabled = on })
        c.addView(look)

        // --- music
        c.addView(ctx.sectionLabel("Музыка"))
        val music = ctx.card(12)
        music.addView(ctx.navRow(R.drawable.ic_notifications, "Сейчас играет", "Трек из Telegram и других плееров в статусе Discord") {
            host.push(NowPlayingScreen(host))
        })
        c.addView(music)

        // --- diagnostics
        c.addView(ctx.sectionLabel("Диагностика"))
        val diag = ctx.card(12)
        diag.addView(ctx.navRow(R.drawable.ic_help, "Журнал событий", "Подключение, ошибки, обнаружение (без токена)") { showLog() })
        diag.addView(ctx.divider())
        diag.addView(ctx.navRow(R.drawable.ic_image, "Очистить кэш изображений", "Картинки и ссылки на ресурсы Discord") {
            AssetResolver.clearCache(); ImageLoader.clearDisk(ctx)
            Toast.makeText(ctx, "Кэш очищен", Toast.LENGTH_SHORT).show()
        })
        diag.addView(ctx.divider())
        diag.addView(ctx.navRow(R.drawable.ic_delete, "Сбросить настройки", "Вход в аккаунт сохраняется") {
            AlertDialog.Builder(ctx).setTitle("Сбросить настройки?")
                .setMessage("Все параметры, исключения и кастомный статус вернутся к значениям по умолчанию.")
                .setPositiveButton("Сбросить") { _, _ ->
                    val wasOn = Prefs.presenceEnabled
                    Prefs.resetSettings()
                    if (wasOn) Auth.setPresence(host, false)
                    Anim.enabled = Prefs.animations
                    host.applyTheme()
                }.setNegativeButton("Отмена", null).show()
        })
        c.addView(diag)

        onPrefs { k -> if (k == Prefs.K_TOKEN || k == Prefs.K_USER) renderAccount() }
        c.staggerChildren()
        return scrollPage(c)
    }

    private fun Observable_post(f: () -> Unit) = app.zeta.core.Observable.main.post(f)

    private fun renderAccount() {
        accountBox.removeAllViews()
        if (Prefs.hasToken) {
            val u = Prefs.user
            accountBox.addView(ctx.navRow(R.drawable.ic_person, u?.displayName ?: "Аккаунт Discord", u?.let { "@${it.username} · вход выполнен" } ?: "вход выполнен") {})
            accountBox.addView(ctx.divider())
            accountBox.addView(ctx.navRow(R.drawable.ic_logout, "Выйти", "Удалить токен с устройства и остановить трансляцию") { Auth.logout(host) })
        } else {
            accountBox.addView(ctx.navRow(R.drawable.ic_login, "Войти через discord.com", "Официальная страница входа") { Auth.startLogin(host) })
            accountBox.addView(ctx.divider())
            accountBox.addView(ctx.navRow(R.drawable.ic_link, "Войти по токену", "Для опытных пользователей") { Auth.manualToken(host) })
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::batteryRow.isInitialized) return
        val pm = ctx.getSystemService(PowerManager::class.java)
        val ignoring = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
        setSub(batteryRow, if (ignoring) "✓ Без ограничений — соединение не будет прерываться" else "Ограничена — Android может разрывать соединение. Нажмите, чтобы изменить")
        val notifOk = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        setSub(notifRow, if (notifOk) "✓ Разрешены — видно состояние и кнопки управления" else "Запрещены — сервис работает, но без кнопок в шторке")
    }

    private fun setSub(row: LinearLayout, s: String) {
        ((row.getChildAt(1) as? LinearLayout)?.getChildAt(1) as? TextView)?.text = s
    }

    private fun openBattery() {
        val tries = listOf(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")),
        )
        for (i in tries) try { ctx.startActivity(i); return } catch (_: Exception) {}
        Toast.makeText(ctx, "Не удалось открыть настройки батареи", Toast.LENGTH_SHORT).show()
    }

    private fun openNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && host.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            host.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 8); return
        }
        val i = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
        try { ctx.startActivity(i) } catch (_: Exception) { Toast.makeText(ctx, "Не удалось открыть настройки уведомлений", Toast.LENGTH_SHORT).show() }
    }

    private fun open(url: String) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { Toast.makeText(ctx, url, Toast.LENGTH_LONG).show() }
    }

    private fun showLog() {
        val tv = ctx.text(AppLog.dump().ifEmpty { "Журнал пуст" }, 11f, Pal.text).apply {
            typeface = android.graphics.Typeface.MONOSPACE; setTextIsSelectable(true)
            setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), ctx.dp(8))
        }
        val sv = ScrollView(ctx).apply { addView(tv) }
        AlertDialog.Builder(ctx).setTitle("Журнал событий").setView(sv)
            .setPositiveButton("Копировать") { _, _ ->
                ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Zeta log", AppLog.dump()))
                Toast.makeText(ctx, "Скопировано", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Очистить") { _, _ -> AppLog.clear() }
            .setNegativeButton("Закрыть", null).show()
        sv.post { sv.fullScroll(View.FOCUS_DOWN) }
    }
}
