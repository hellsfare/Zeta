package app.zeta.ui.screens

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import app.zeta.R
import app.zeta.core.DeviceMode
import app.zeta.core.ImageLoader
import app.zeta.core.Prefs
import app.zeta.core.PresenceState
import app.zeta.gateway.GatewayClient
import app.zeta.ui.Auth
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.*

class HomeScreen(host: MainActivity) : Screen(host) {
    override val title = "Zeta"
    override val subtitle = "Статус и активность Discord"

    private val cards = ArrayList<ActivityCardView>()

    override fun create(): View {
        val c = ctx.vbox()

        // --- profile hero
        // Layout fix (avatar bug): the avatar used to live inside the info row with a -40dp top margin.
        // A LinearLayout clips its children to its own bounds, so the half of the avatar that overlapped
        // the banner was cut off, and the ImageView relied on outline clipping for its circle.
        // Now every child of the hero is positioned inside the hero's bounds (FrameLayout + explicit top
        // margins), and the avatar draws its own circle (AvatarView). Nothing depends on clipChildren.
        val bannerH = ctx.dp(76)
        val avatarSize = ctx.dp(88)
        val hero = FrameLayout(ctx).apply {
            background = rounded(Pal.surface, ctx.dpf(18f), Pal.stroke, ctx.hairline())
            layoutParams = lp().margins(0, 0, 0, ctx.dp(12))
        }
        val banner = View(ctx).apply {
            background = GradientDrawable().apply {
                setColor(if (Pal.dark) 0xFF1C1C1C.toInt() else 0xFF0A0A0A.toInt())
                cornerRadii = floatArrayOf(ctx.dpf(18f), ctx.dpf(18f), ctx.dpf(18f), ctx.dpf(18f), 0f, 0f, 0f, 0f)
            }
        }
        hero.addView(banner, FrameLayout.LayoutParams(MATCH, bannerH, Gravity.TOP))
        // connection state sits in the banner corner, so the name row keeps its full width
        val connPill = ctx.pill("", Pal.grey)
        hero.addView(connPill, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { topMargin = ctx.dp(14); marginEnd = ctx.dp(14) })

        val infoRow = ctx.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = avatarSize / 2 + ctx.dp(16)
            setPaddingRelative(ctx.dp(16) + avatarSize + ctx.dp(12), ctx.dp(8), ctx.dp(16), ctx.dp(14))
        }
        val names = ctx.vbox()
        val displayName = ctx.text("", 18f, Pal.header, bold = true, lines = 1)
        val username = ctx.text("", 13f, Pal.muted, lines = 1)
        names.addView(displayName); names.addView(username)
        infoRow.addView(names, LinearLayout.LayoutParams(0, WRAP, 1f))
        hero.addView(infoRow, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP).apply { topMargin = bannerH })

        val avatarBox = FrameLayout(ctx)
        val avatar = AvatarView(ctx).apply { ringColor = Pal.surface; ringWidth = ctx.dpf(5f); contentDescription = "Аватар" }
        avatarBox.addView(avatar, FrameLayout.LayoutParams(MATCH, MATCH))
        val indicator = StatusIndicator(ctx).apply { ringColor = Pal.surface }
        avatarBox.addView(indicator, FrameLayout.LayoutParams(ctx.dp(26), ctx.dp(26), Gravity.BOTTOM or Gravity.END))
        hero.addView(avatarBox, FrameLayout.LayoutParams(avatarSize, avatarSize, Gravity.TOP or Gravity.START).apply {
            topMargin = bannerH - avatarSize / 2; marginStart = ctx.dp(16)
        })
        c.addView(hero)

        // --- login prompt
        val loginCard = ctx.card().apply {
            addView(ctx.text("Войдите в Discord", 17f, Pal.header, bold = true))
            addView(ctx.text("Нужно для смены типа устройства и показа активности. Вход — на официальной странице discord.com или по токену.", 14f, Pal.muted), lp().margins(0, ctx.dp(4), 0, ctx.dp(12)))
            val row = ctx.hbox()
            row.addView(ctx.button("Войти", BtnStyle.PRIMARY, R.drawable.ic_login) { Auth.startLogin(host) }, LinearLayout.LayoutParams(0, WRAP, 1f).margins(0, 0, ctx.dp(8), 0))
            row.addView(ctx.button("По токену", BtnStyle.SECONDARY, R.drawable.ic_link) { Auth.manualToken(host) }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(row)
        }
        c.addView(loginCard)

        // --- master switch
        val master = ctx.card()
        lateinit var masterRow: ToggleRow
        masterRow = ToggleRow(ctx, R.drawable.ic_bolt, "Трансляция статуса", "Подключение к Discord с выбранным устройством и активностью", Prefs.presenceEnabled) { on ->
            val result = Auth.setPresence(host, on)
            if (result != on) masterRow.switch.setChecked(result, animate = true)
        }
        master.addView(masterRow)
        c.addView(master)

        // --- now showing
        c.addView(ctx.sectionLabel("Сейчас отображается"))
        val nowCard = ctx.card()
        c.addView(nowCard)

        // --- quick controls
        c.addView(ctx.sectionLabel("Быстрые настройки"))
        val quick = ctx.card()
        quick.addView(ctx.text("Тип устройства", 13f, Pal.muted, bold = true), lp().margins(0, 0, 0, ctx.dp(8)))
        val seg = Segmented(ctx, listOf("📱  Mobile", "🖥  Desktop"), if (Prefs.deviceMode == DeviceMode.MOBILE) 0 else 1) { i ->
            Prefs.deviceMode = if (i == 0) DeviceMode.MOBILE else DeviceMode.DESKTOP
        }
        quick.addView(seg, lp().margins(0, 0, 0, ctx.dp(8)))
        quick.addView(ctx.divider())
        val detRow = ToggleRow(ctx, R.drawable.ic_radar, "Обнаружение приложений", "Показывать приложение, открытое на экране", Prefs.detectionEnabled) { Prefs.detectionEnabled = it }
        quick.addView(detRow)
        val custRow = ToggleRow(ctx, R.drawable.ic_edit, "Кастомные активности", "Свои активности с картинкой и описанием", Prefs.customEnabled) { on ->
            Prefs.customEnabled = on
            if (on && Prefs.customList.isEmpty()) host.push(CustomListScreen(host))
        }
        quick.addView(custRow)
        c.addView(quick)

        // --- bindings
        fun renderProfile() {
            val u = Prefs.user
            loginCard.visibility = if (Prefs.hasToken) View.GONE else View.VISIBLE
            displayName.text = u?.displayName ?: if (Prefs.hasToken) "Аккаунт Discord" else "Гость"
            username.text = u?.let { "@${it.username}" } ?: "не выполнен вход"
            val url = u?.avatarUrl(160)
            if (url == null) avatar.setPlaceholder(R.drawable.ic_person)
            else ImageLoader.load(avatar, url, avatarSize) { bmp -> if (bmp != null) avatar.setBitmap(bmp) else avatar.setPlaceholder(R.drawable.ic_person) }
            indicator.status = Prefs.onlineStatus
            indicator.mobile = Prefs.deviceMode == DeviceMode.MOBILE
            seg.select(if (Prefs.deviceMode == DeviceMode.MOBILE) 0 else 1, false)
        }
        renderProfile()

        bind(PresenceState.conn) { conn ->
            val running = PresenceState.serviceRunning.value
            val color = when {
                !running -> Pal.grey
                conn.state == GatewayClient.State.READY -> Pal.green
                conn.state == GatewayClient.State.FAILED -> Pal.red
                else -> Pal.yellow
            }
            connPill.setPill(if (running) conn.title else "Выключено", color)
            indicator.alpha = if (running && conn.state == GatewayClient.State.READY) 1f else 0.45f
        }
        bind(PresenceState.serviceRunning) { running ->
            masterRow.switch.setChecked(running || Prefs.presenceEnabled, animate = true)
            val conn = PresenceState.conn.value
            connPill.setPill(if (running) conn.title else "Выключено", if (running) Pal.yellow else Pal.grey)
            if (running && conn.state == GatewayClient.State.READY) connPill.setPill(conn.title, Pal.green)
        }
        bind(PresenceState.activities) { acts ->
            nowCard.removeAllViews(); cards.clear()
            if (!PresenceState.serviceRunning.value) {
                nowCard.addView(ctx.emptyState(R.drawable.ic_bolt, "Трансляция выключена", "Включите её выше, чтобы Discord показывал выбранное устройство и активность."))
            } else if (acts.isEmpty()) {
                nowCard.addView(ctx.emptyState(R.drawable.ic_sports_esports, "Нет активности", "Откройте игру или приложение, либо включите кастомный статус."))
            } else acts.forEachIndexed { i, a ->
                if (i > 0) nowCard.addView(ctx.divider())
                val v = ActivityCardView(ctx); v.bind(a); cards += v; nowCard.addView(v)
            }
        }
        onPrefs { key ->
            when (key) {
                Prefs.K_DETECTION -> detRow.switch.setChecked(Prefs.detectionEnabled, true)
                Prefs.K_CUSTOM_ON -> custRow.switch.setChecked(Prefs.customEnabled, true)
                Prefs.K_PRESENCE -> masterRow.switch.setChecked(Prefs.presenceEnabled, true)
                Prefs.K_USER, Prefs.K_TOKEN, Prefs.K_DEVICE, Prefs.K_STATUS -> renderProfile()
            }
        }
        everySecond { cards.forEach { it.tick() } }
        c.staggerChildren()
        return scrollPage(c)
    }
}
