package app.zeta.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import app.zeta.R
import app.zeta.core.CustomRpc
import app.zeta.core.ImageLoader
import app.zeta.core.Prefs
import app.zeta.core.PresenceState
import app.zeta.detect.ForegroundDetector
import app.zeta.gateway.ActivityType
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.*

class ActivityScreen(host: MainActivity) : Screen(host) {
    override val title = "Activity Detection"
    override val subtitle = "Что вы сейчас делаете — как в Discord Desktop"

    private lateinit var permCard: LinearLayout
    private val intervals = intArrayOf(3, 5, 10, 30)

    override fun create(): View {
        val c = ctx.vbox()

        // --- permission
        permCard = ctx.card().apply {
            background = rounded(Pal.alpha(Pal.yellow, 0.12f), ctx.dpf(16f), Pal.alpha(Pal.yellow, 0.5f), ctx.dp(1))
            val row = ctx.hbox()
            row.addView(ctx.iconBadge(R.drawable.ic_shield, Pal.yellow, Pal.alpha(Pal.yellow, 0.18f)), LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)).margins(0, 0, ctx.dp(12), 0))
            val col = ctx.vbox()
            col.addView(ctx.text("Нужен доступ к истории использования", 15f, Pal.header, bold = true))
            col.addView(ctx.text("Android сообщает, какое приложение открыто на экране, только приложениям с этим специальным разрешением. Данные не покидают устройство — в Discord уходит лишь название активности.", 13f, Pal.text))
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(row)
            addView(ctx.button("Открыть настройки доступа", BtnStyle.PRIMARY, R.drawable.ic_open_in_new) { openUsageAccess() }, lp().margins(0, ctx.dp(12), 0, 0))
        }
        c.addView(permCard, lp().margins(0, 0, 0, ctx.dp(12)))

        // --- live detection
        c.addView(ctx.sectionLabel("Обнаружено сейчас"))
        val live = ctx.card()
        val liveRow = ctx.hbox()
        val liveIcon = ImageView(ctx).apply { roundClip(ctx.dpf(12f)) }
        liveRow.addView(liveIcon, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)).margins(0, 0, ctx.dp(12), 0))
        val liveCol = ctx.vbox()
        val liveName = ctx.text("", 16f, Pal.header, bold = true, lines = 1)
        val liveSub = ctx.text("", 13f, Pal.muted, lines = 2)
        liveCol.addView(liveName); liveCol.addView(liveSub)
        liveRow.addView(liveCol, LinearLayout.LayoutParams(0, WRAP, 1f))
        val livePill = ctx.pill("", Pal.grey)
        liveRow.addView(livePill)
        live.addView(liveRow)
        c.addView(live)

        // --- master toggles
        c.addView(ctx.sectionLabel("Отображение"))
        val main = ctx.card(12)
        val actRow = ToggleRow(ctx, R.drawable.ic_visibility, "Показывать активность", "Главный переключатель: обнаруженные приложения и кастомный статус", Prefs.activityEnabled) { Prefs.activityEnabled = it }
        val detRow = ToggleRow(ctx, R.drawable.ic_radar, "Автообнаружение приложений", "Определять приложение на экране через UsageStats", Prefs.detectionEnabled) { on ->
            Prefs.detectionEnabled = on
            if (on && !ForegroundDetector.hasPermission(ctx)) openUsageAccess()
        }
        main.addView(actRow); main.addView(ctx.divider()); main.addView(detRow)
        c.addView(main)

        // --- games / apps
        c.addView(ctx.sectionLabel("Игры и приложения"))
        val typeTitles = ActivityType.ALL.map { CustomRpc.typeTitle(it) }
        fun typeCard(iconRes: Int, title: String, sub: String, on: Boolean, type: Int, setOn: (Boolean) -> Unit, setType: (Int) -> Unit): Pair<ToggleRow, ChipGroup> {
            val card = ctx.card(12)
            val row = ToggleRow(ctx, iconRes, title, sub, on, setOn)
            card.addView(row)
            val chipsBox = ctx.vbox(16, 0).apply { setPadding(0, ctx.dp(4), 0, ctx.dp(4)) }
            chipsBox.addView(ctx.text("Тип активности в Discord", 12f, Pal.muted, bold = true), lp().margins(0, 0, 0, ctx.dp(6)))
            val chips = ChipGroup(ctx, typeTitles, ActivityType.ALL.indexOf(type).coerceAtLeast(0)) { i -> setType(ActivityType.ALL[i]) }
            chipsBox.addView(chips)
            card.addView(chipsBox)
            c.addView(card, lp().margins(0, 0, 0, ctx.dp(10)))
            return row to chips
        }
        val (gamesRow, gameChips) = typeCard(R.drawable.ic_sports_esports, "Игры", "Приложения из категории «Игры» и отмеченные вами", Prefs.showGames, Prefs.gameType,
            { Prefs.showGames = it }, { Prefs.gameType = it })
        val (appsRow, appChips) = typeCard(R.drawable.ic_apps, "Обычные приложения", "Браузеры, плееры, мессенджеры и т.д.", Prefs.showApps, Prefs.appType,
            { Prefs.showApps = it }, { Prefs.appType = it })

        // --- exclusions
        val exCard = ctx.card(12)
        val exRow = ctx.navRow(R.drawable.ic_close, "Исключения", "") { host.openApps(3) }
        exCard.addView(exRow)
        exCard.addView(ctx.divider())
        exCard.addView(ctx.navRow(R.drawable.ic_apps, "Все приложения", "Список, иконки, статус, пометка «игра»") { host.openApps(0) })
        c.addView(exCard)

        // --- refresh behaviour
        c.addView(ctx.sectionLabel("Автообновление"))
        val upd = ctx.card()
        upd.addView(ctx.text("Интервал проверки", 13f, Pal.muted, bold = true), lp().margins(0, 0, 0, ctx.dp(6)))
        val intChips = ChipGroup(ctx, intervals.map { "$it с" }, intervals.indexOf(Prefs.pollIntervalSec).coerceAtLeast(1)) { i -> Prefs.pollIntervalSec = intervals[i] }
        upd.addView(intChips)
        upd.addView(ctx.text("Опрос идёт только при включённом экране. Чем больше интервал, тем меньше расход батареи.", 12f, Pal.muted), lp().margins(0, ctx.dp(8), 0, ctx.dp(4)))
        c.addView(upd)
        val upd2 = ctx.card(12)
        val offRow = ToggleRow(ctx, R.drawable.ic_schedule, "Сбрасывать при выключении экрана", "Убирать активность, когда экран гаснет", Prefs.clearOnScreenOff) { Prefs.clearOnScreenOff = it }
        val iconRow = ToggleRow(ctx, R.drawable.ic_image, "Иконки приложений в Discord", "", Prefs.showIcons) { on ->
            Prefs.showIcons = on
            if (on && Prefs.applicationId.isBlank()) Toast.makeText(ctx, "Для картинок укажите Application ID в Settings", Toast.LENGTH_LONG).show()
        }
        upd2.addView(offRow); upd2.addView(ctx.divider()); upd2.addView(iconRow)
        c.addView(upd2, lp().margins(0, ctx.dp(10), 0, 0))

        // --- custom status
        c.addView(ctx.sectionLabel("Кастомный статус"))
        val cs = ctx.card(12)
        val csRow = ToggleRow(ctx, R.drawable.ic_edit, "Кастомные активности", "", Prefs.customEnabled) { on ->
            Prefs.customEnabled = on
            if (on && Prefs.customList.isEmpty()) host.push(CustomListScreen(host))
        }
        cs.addView(csRow); cs.addView(ctx.divider())
        cs.addView(ctx.navRow(R.drawable.ic_tune, "Мои активности", "Создать, изменить, включить несколько сразу") { host.push(CustomListScreen(host)) })
        c.addView(cs)

        // --- render
        fun renderSubs() {
            val ex = Prefs.excluded.size
            (exRow.getChildAt(1) as? LinearLayout)?.let { col -> (col.getChildAt(1) as? android.widget.TextView)?.text = "Не показывать выбранные приложения · $ex" }
            iconRow.subtitleView?.text = if (Prefs.applicationId.isBlank()) "Требуется Application ID (Settings)" else "Иконка из Google Play через ваш Application ID"
            val all = Prefs.customList
            val on = all.count { it.enabled && it.name.isNotBlank() }
            csRow.subtitleView?.text = when {
                all.isEmpty() -> "Не настроены"
                on == 0 -> "Создано: ${all.size}, ни одна не включена"
                else -> "Включено: ${minOf(on, Prefs.MAX_CUSTOM_SENT)} из ${all.size} · показываются первыми"
            }
            listOf(gamesRow, appsRow, detRow).forEach { it.setRowEnabled(Prefs.activityEnabled) }
        }
        fun renderLive() {
            val perm = ForegroundDetector.hasPermission(ctx)
            permCard.visibility = if (perm) View.GONE else View.VISIBLE
            val fg = PresenceState.foreground.value
            val running = PresenceState.serviceRunning.value
            when {
                !Prefs.detectionEnabled -> { liveName.text = "Обнаружение выключено"; liveSub.text = "Включите автообнаружение ниже"; livePill.setPill("Выкл", Pal.grey); liveIcon.setImageResource(R.drawable.ic_radar); liveIcon.imageTintList = android.content.res.ColorStateList.valueOf(Pal.muted) }
                !perm -> { liveName.text = "Нет разрешения"; liveSub.text = "Выдайте доступ к истории использования"; livePill.setPill("Нужен доступ", Pal.yellow); liveIcon.setImageResource(R.drawable.ic_shield); liveIcon.imageTintList = android.content.res.ColorStateList.valueOf(Pal.yellow) }
                !running -> { liveName.text = "Трансляция выключена"; liveSub.text = "Обнаружение работает, пока включена трансляция статуса (Home)"; livePill.setPill("Ожидание", Pal.grey); liveIcon.setImageResource(R.drawable.ic_bolt); liveIcon.imageTintList = android.content.res.ColorStateList.valueOf(Pal.muted) }
                fg == null -> { liveName.text = "Ничего не обнаружено"; liveSub.text = "Откройте игру или приложение — оно появится здесь"; livePill.setPill("Поиск", Pal.accent); liveIcon.setImageResource(R.drawable.ic_sports_esports); liveIcon.imageTintList = android.content.res.ColorStateList.valueOf(Pal.muted) }
                else -> {
                    liveIcon.imageTintList = null
                    ImageLoader.loadAppIcon(liveIcon, fg.pkg, ctx.dp(48))
                    liveName.text = fg.label
                    liveSub.text = (if (fg.isGame) "Игра · " else "Приложение · ") + fg.reason + " · " + formatElapsed(System.currentTimeMillis() - fg.since)
                    livePill.setPill(if (fg.shown) "В Discord" else "Скрыто", if (fg.shown) Pal.green else Pal.grey)
                }
            }
        }
        renderSubs(); renderLive()
        bind(PresenceState.foreground) { renderLive() }
        bind(PresenceState.serviceRunning) { renderLive() }
        onPrefs { k ->
            when (k) {
                Prefs.K_ACTIVITY -> actRow.switch.setChecked(Prefs.activityEnabled, true)
                Prefs.K_DETECTION -> detRow.switch.setChecked(Prefs.detectionEnabled, true)
                Prefs.K_GAMES -> gamesRow.switch.setChecked(Prefs.showGames, true)
                Prefs.K_APPS -> appsRow.switch.setChecked(Prefs.showApps, true)
                Prefs.K_GAME_TYPE -> gameChips.set(ActivityType.ALL.indexOf(Prefs.gameType).coerceAtLeast(0))
                Prefs.K_APP_TYPE -> appChips.set(ActivityType.ALL.indexOf(Prefs.appType).coerceAtLeast(0))
                Prefs.K_CUSTOM_ON -> csRow.switch.setChecked(Prefs.customEnabled, true)
            }
            renderSubs(); renderLive()
        }
        everySecond { if (PresenceState.foreground.value != null) renderLive() }
        c.staggerChildren()
        return scrollPage(c)
    }

    override fun onResume() {
        super.onResume()
        // The user may come back from the system "Usage access" screen.
        val perm = ForegroundDetector.hasPermission(ctx)
        PresenceState.usagePermission.set(perm)
        if (::permCard.isInitialized) permCard.visibility = if (perm) View.GONE else View.VISIBLE
    }

    private fun openUsageAccess() {
        val pkgIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:" + ctx.packageName))
        try { ctx.startActivity(pkgIntent) } catch (_: Exception) {
            try { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            catch (_: Exception) { Toast.makeText(ctx, "Откройте: Настройки → Приложения → Специальный доступ → Доступ к истории использования", Toast.LENGTH_LONG).show() }
        }
    }
}
