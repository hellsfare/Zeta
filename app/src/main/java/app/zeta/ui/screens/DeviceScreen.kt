package app.zeta.ui.screens

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import app.zeta.R
import app.zeta.core.DeviceMode
import app.zeta.core.OnlineStatus
import app.zeta.core.Prefs
import app.zeta.core.PresenceState
import app.zeta.gateway.GatewayClient
import app.zeta.service.DeviceTileService
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.*

class DeviceScreen(host: MainActivity) : Screen(host) {
    override val title = "Device Status"
    override val subtitle = "Как Discord видит ваше устройство"

    private class Option(val mode: DeviceMode, val view: LinearLayout, val check: View, val indicator: StatusIndicator)

    override fun create(): View {
        val c = ctx.vbox()
        val options = ArrayList<Option>()

        val current = ctx.card()
        val curRow = ctx.hbox()
        val curIcon = ctx.iconBadge(R.drawable.ic_desktop_windows, Pal.onAccent, Pal.accent)
        curRow.addView(curIcon, LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(44)).margins(0, 0, ctx.dp(12), 0))
        val curCol = ctx.vbox()
        val curTitle = ctx.text("", 17f, Pal.header, bold = true)
        val curSub = ctx.text("", 13f, Pal.muted)
        curCol.addView(ctx.text("ТЕКУЩИЙ РЕЖИМ", 11f, Pal.muted, bold = true)); curCol.addView(curTitle); curCol.addView(curSub)
        curRow.addView(curCol, LinearLayout.LayoutParams(0, WRAP, 1f))
        current.addView(curRow)
        c.addView(current)

        c.addView(ctx.sectionLabel("Выберите тип устройства"))
        val wide = ctx.resources.configuration.screenWidthDp >= 360
        val grid = if (wide) ctx.hbox().apply { gravity = Gravity.TOP } else ctx.vbox()
        for (mode in DeviceMode.entries) {
            val card = ctx.vbox(14, 16).apply { isClickable = true; contentDescription = mode.title }
            val top = ctx.hbox()
            top.addView(ctx.iconBadge(if (mode == DeviceMode.MOBILE) R.drawable.ic_smartphone else R.drawable.ic_desktop_windows, Pal.header, Pal.surfaceHi),
                LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)))
            top.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            val check = ctx.iconBadge(R.drawable.ic_check, Pal.onAccent, Pal.accent)
            top.addView(check, LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24)))
            card.addView(top)
            card.addView(ctx.text(mode.title, 17f, Pal.header, bold = true), lp().margins(0, ctx.dp(12), 0, ctx.dp(2)))
            card.addView(ctx.text(if (mode == DeviceMode.MOBILE) "Discord покажет значок телефона рядом с вашим статусом."
                                  else "Как Discord для ПК: обычный кружок статуса без значка телефона.", 13f, Pal.muted))
            val preview = ctx.hbox().apply { setPadding(0, ctx.dp(12), 0, 0) }
            val ind = StatusIndicator(ctx).apply { mobile = mode == DeviceMode.MOBILE; status = Prefs.onlineStatus; ringColor = Pal.surface }
            preview.addView(ind, LinearLayout.LayoutParams(ctx.dp(18), ctx.dp(18)).margins(0, 0, ctx.dp(8), 0))
            preview.addView(ctx.text("Предпросмотр", 12f, Pal.muted))
            card.addView(preview)
            card.setOnClickListener { Prefs.deviceMode = mode }
            card.pressFeedback()
            val o = Option(mode, card, check, ind)
            options += o
            grid.addView(card, if (wide) LinearLayout.LayoutParams(0, MATCH, 1f).margins(if (mode == DeviceMode.DESKTOP) ctx.dp(6) else 0, 0, if (mode == DeviceMode.MOBILE) ctx.dp(6) else 0, 0)
                               else lp().margins(0, 0, 0, ctx.dp(10)))
        }
        c.addView(grid, lp().margins(0, 0, 0, ctx.dp(12)))

        // quick switch
        val quick = ctx.card()
        quick.addView(ctx.text("Быстрое переключение", 15f, Pal.header, bold = true))
        quick.addView(ctx.text("Плитка в шторке уведомлений и кнопка в уведомлении сервиса меняют режим в один тап.", 13f, Pal.muted), lp().margins(0, ctx.dp(4), 0, ctx.dp(12)))
        val qRow = ctx.hbox()
        qRow.addView(ctx.button("Переключить", BtnStyle.PRIMARY, R.drawable.ic_refresh) { Prefs.deviceMode = Prefs.deviceMode.other() },
            LinearLayout.LayoutParams(0, WRAP, 1f).margins(0, 0, ctx.dp(8), 0))
        qRow.addView(ctx.button("Плитка", BtnStyle.SECONDARY, R.drawable.ic_add) { addTile() }, LinearLayout.LayoutParams(0, WRAP, 1f))
        quick.addView(qRow)
        c.addView(quick)

        // online status
        c.addView(ctx.sectionLabel("Статус в сети"))
        val statusCard = ctx.card()
        val chips = ChipGroup(ctx, OnlineStatus.entries.map { it.title }, Prefs.onlineStatus.ordinal) { i -> Prefs.onlineStatus = OnlineStatus.entries[i] }
        statusCard.addView(chips)
        statusCard.addView(ctx.text("Применяется к сессии этого приложения. Discord объединяет статусы всех ваших сессий.", 12f, Pal.muted), lp().margins(0, ctx.dp(10), 0, 0))
        c.addView(statusCard)

        // explanation
        c.addView(ctx.sectionLabel("Как это работает"))
        val info = ctx.card()
        info.addView(ctx.text(
            "• Приложение держит собственную сессию Discord и при подключении сообщает выбранный тип клиента. Смена режима переподключает сессию — изменение видно через несколько секунд.\n\n" +
            "• Discord показывает тип по всем активным сессиям. Если у вас одновременно открыт Discord на ПК, будет виден ПК; значок телефона появляется, когда «мобильные» сессии — единственные активные.\n\n" +
            "• Режим работает, только пока включена трансляция статуса (Home).", 13f, Pal.text))
        c.addView(info)

        fun render(animate: Boolean) {
            val m = Prefs.deviceMode
            curTitle.text = m.title
            val conn = PresenceState.conn.value
            curSub.text = when {
                !PresenceState.serviceRunning.value -> "Сохранено. Будет применено при включении трансляции"
                conn.state == GatewayClient.State.READY -> "Применено к активной сессии"
                else -> "Применяется: ${conn.title}"
            }
            (curIcon.getChildAt(0) as android.widget.ImageView).setImageResource(if (m == DeviceMode.MOBILE) R.drawable.ic_smartphone else R.drawable.ic_desktop_windows)
            options.forEach { o ->
                val on = o.mode == m
                o.view.background = rounded(Pal.surface, ctx.dpf(16f), if (on) Pal.accent else Pal.surface, ctx.dp(2))
                o.check.visibility = if (on) View.VISIBLE else View.INVISIBLE
                o.indicator.status = Prefs.onlineStatus
                if (on && animate && Anim.enabled) { o.check.scaleX = 0f; o.check.scaleY = 0f; o.check.animate().scaleX(1f).scaleY(1f).setDuration(200).start() }
            }
        }
        render(false)
        onPrefs { k -> if (k == Prefs.K_DEVICE || k == Prefs.K_STATUS) { render(k == Prefs.K_DEVICE); chips.set(Prefs.onlineStatus.ordinal) } }
        bind(PresenceState.conn) { render(false) }
        bind(PresenceState.serviceRunning) { render(false) }
        c.staggerChildren()
        return scrollPage(c)
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            val sbm = ctx.getSystemService(StatusBarManager::class.java)
            sbm.requestAddTileService(ComponentName(ctx, DeviceTileService::class.java), "Discord: устройство",
                Icon.createWithResource(ctx, R.drawable.ic_smartphone), ctx.mainExecutor) { result ->
                val msg = when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Плитка добавлена"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Плитка уже добавлена"
                    else -> "Плитка не добавлена"
                }
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(ctx, "Откройте шторку → карандаш (изменить) → перетащите плитку «Discord: устройство».", Toast.LENGTH_LONG).show()
        }
    }
}
