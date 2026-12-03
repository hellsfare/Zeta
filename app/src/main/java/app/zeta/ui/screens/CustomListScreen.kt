package app.zeta.ui.screens

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import app.zeta.R
import app.zeta.core.CustomRpc
import app.zeta.core.ImageLoader
import app.zeta.core.Prefs
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.*

/** List of the user's custom activities: several can exist, every enabled one is sent to Discord. */
class CustomListScreen(host: MainActivity) : Screen(host) {
    override val title = "Мои активности"
    override val subtitle = "Кастомный Rich Presence"

    private lateinit var list: LinearLayout
    private lateinit var masterRow: ToggleRow

    override fun create(): View {
        val c = ctx.vbox()

        val master = ctx.card(12)
        masterRow = ToggleRow(ctx, R.drawable.ic_bolt, "Показывать кастомные активности",
            "Включённые активности видны в профиле Discord (до ${Prefs.MAX_CUSTOM_SENT} одновременно)", Prefs.customEnabled) { on ->
            Prefs.customEnabled = on
        }
        master.addView(masterRow)
        c.addView(master)

        c.addView(ctx.sectionLabel("Активности"))
        list = ctx.card(8)
        c.addView(list)
        c.addView(ctx.button("Добавить активность", BtnStyle.PRIMARY, R.drawable.ic_add) { host.push(CustomStatusScreen(host, null)) },
            lp().margins(0, ctx.dp(12), 0, 0))

        c.addView(ctx.sectionLabel("Как это учитывает Discord"))
        val info = ctx.card()
        info.addView(ctx.text(
            "• Активность видна другим в профиле и списке участников, таймер показывает длительность сессии.\n" +
            "• Название, описание, состояние, картинки и до двух кнопок передаются в официальных полях Activity.\n" +
            "• Discord не засчитывает такие активности в игровое время, Quests, значки или достижения — это возможно только для игр, которые Discord определяет сам или которые интегрировали официальный SDK.",
            13f, Pal.muted))
        c.addView(info)

        render()
        onPrefs { k -> if (k == Prefs.K_CUSTOM_LIST || k == Prefs.K_CUSTOM_ON || k == Prefs.K_APP_ID) { masterRow.switch.setChecked(Prefs.customEnabled, true); render() } }
        c.staggerChildren()
        return scrollPage(c)
    }

    override fun onResume() { super.onResume(); if (::list.isInitialized) render() }

    private fun render() {
        list.removeAllViews()
        val items = Prefs.customList
        if (items.isEmpty()) {
            list.addView(ctx.emptyState(R.drawable.ic_edit, "Пока пусто", "Создайте первую активность: название, описание, картинка и кнопки."))
            return
        }
        items.forEachIndexed { i, a ->
            if (i > 0) list.addView(View(ctx).apply { setBackgroundColor(Pal.divider) }, lp(MATCH, ctx.hairline()).margins(ctx.dp(64), 0, 0, 0))
            list.addView(row(a))
        }
    }

    private fun row(a: CustomRpc): View {
        val r = ctx.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(64)
            setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
            background = ctx.ripple(null, ctx.dpf(12f))
            setOnClickListener { host.push(CustomStatusScreen(host, a.id)) }
        }
        val thumb = FrameLayout(ctx).apply { background = rounded(Pal.surfaceHi, ctx.dpf(10f)) }
        thumb.addView(ctx.icon(R.drawable.ic_image, Pal.faint, 20), FrameLayout.LayoutParams(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
        val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; roundClip(ctx.dpf(10f)) }
        thumb.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        ImageLoader.loadUrl(img, CustomRpc.previewUrl(a.largeImage, a.effectiveAppId(Prefs.applicationId)), ctx.dp(44))
        r.addView(thumb, LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(44)).margins(0, 0, ctx.dp(12), 0))
        val col = ctx.vbox()
        col.addView(ctx.text(a.name.ifBlank { "Без названия" }, 15f, Pal.header, bold = true, lines = 1))
        val sub = listOf(CustomRpc.typeTitle(a.type), a.details, a.state).filter { it.isNotBlank() }.joinToString(" · ")
        col.addView(ctx.text(sub, 13f, Pal.muted, lines = 1))
        r.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        val sw = DiscordSwitch(ctx).apply { setChecked(a.enabled) }
        sw.onChange = { on ->
            if (on && a.validate().isNotEmpty()) {
                sw.setChecked(false, animate = true)
                Toast.makeText(ctx, "Откройте активность и исправьте ошибки", Toast.LENGTH_SHORT).show()
            } else {
                if (on && Prefs.customList.count { it.enabled } >= Prefs.MAX_CUSTOM_SENT)
                    Toast.makeText(ctx, "Discord получит только первые ${Prefs.MAX_CUSTOM_SENT} включённых", Toast.LENGTH_SHORT).show()
                Prefs.setCustomActive(a.id, on)
            }
        }
        r.addView(sw, LinearLayout.LayoutParams(WRAP, WRAP).margins(ctx.dp(12), 0, 0, 0))
        return r
    }
}
