package app.zeta.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.zeta.R
import app.zeta.ui.Auth
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.*

class AboutScreen(host: MainActivity) : Screen(host) {
    override val title = "О Zeta"
    override val subtitle = "О приложении"

    override fun create(): View {
        val c = ctx.vbox()
        val version = try {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
            "${pi.versionName} ($code)"
        } catch (_: Exception) { "?" }

        val hero = ctx.card(24).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val logo = android.widget.FrameLayout(ctx).apply { background = rounded(0xFFFFFFFF.toInt(), ctx.dpf(22f), Pal.stroke, ctx.hairline()) }
        logo.addView(android.widget.ImageView(ctx).apply { setImageResource(R.drawable.ic_zeta_mark) },
            android.widget.FrameLayout.LayoutParams(ctx.dp(56), ctx.dp(56), Gravity.CENTER))
        hero.addView(logo, LinearLayout.LayoutParams(ctx.dp(84), ctx.dp(84)).margins(0, 0, 0, ctx.dp(14)))
        hero.addView(ctx.text("Zeta", 26f, Pal.header, bold = true).apply { gravity = Gravity.CENTER })
        hero.addView(ctx.text("Версия $version · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", 13f, Pal.muted).apply { gravity = Gravity.CENTER })
        hero.addView(ctx.text("Статус и Rich Presence для Discord: тип устройства, активность приложения на экране и собственные активности. Без root, без LSPosed, без вмешательства в клиент Discord.", 14f, Pal.text).apply { gravity = Gravity.CENTER },
            lp().margins(0, ctx.dp(10), 0, 0))
        c.addView(hero)

        section(c, "Возможности", listOf(
            "Несколько собственных активностей: название, описание, состояние, картинки, кнопки, таймер",
            "Картинки: ссылка, загрузка из галереи в ассеты вашего приложения Discord или готовый ассет",
            "Привязка к своему приложению Discord (Application ID) — общий или для каждой активности",
            "Activity Detection: приложение на экране через официальный UsageStats API",
            "Device Status: Mobile / Desktop, плитка быстрых настроек, кнопка в уведомлении",
            "Автопереподключение, запуск после перезагрузки, экономия батареи",
            "Светлая и тёмная тема, чистый чёрный для OLED",
        ))
        section(c, "Что Discord учитывает", listOf(
            "Учитывается: отображение активности в профиле и списке участников, длительность сессии (таймер), картинки, кнопки",
            "Не учитывается: игровое время в статистике, Quests, значки и достижения — Discord начисляет их только за игры, которые определяет сам (детектор на ПК, консоли) или которые интегрировали его SDK",
            "Привязать активность к чужой игре официально нельзя — только к приложению, которым вы владеете",
        ))
        section(c, "Ограничения", listOf(
            "Discord объединяет все ваши сессии: значок телефона виден, только когда открыты лишь «мобильные» сессии",
            "Android не даёт видеть фоновые приложения — определяется только приложение на экране",
            "Картинки в Discord требуют Application ID; загрузка из галереи работает только для своего приложения",
            "Сторонние клиенты не поддерживаются Discord официально — см. предупреждение ниже",
        ))

        c.addView(ctx.sectionLabel("Предупреждение"))
        c.addView(ctx.card().apply { addView(ctx.text(Auth.DISCLAIMER, 13f, Pal.text)) })

        c.addView(ctx.sectionLabel("Лицензии"))
        val credits = ctx.card(12)
        credits.addView(ctx.navRow(R.drawable.ic_shield, "Лицензия OSL-3.0", "Исходный код Zeta распространяется на условиях OSL-3.0") { open("https://opensource.org/license/osl-3-0-php") })
        credits.addView(ctx.divider())
        credits.addView(ctx.navRow(R.drawable.ic_edit, "Texturina", "Начертание буквы Z в иконке, SIL OFL 1.1") { open("https://fonts.google.com/specimen/Texturina") })
        credits.addView(ctx.divider())
        credits.addView(ctx.navRow(R.drawable.ic_image, "Material Symbols", "Иконки Google, Apache-2.0") { open("https://fonts.google.com/icons") })
        c.addView(credits)
        c.addView(ctx.text("Не связано с Discord Inc. Discord — товарный знак Discord Inc.", 12f, Pal.faint).apply { gravity = Gravity.CENTER }, lp().margins(0, ctx.dp(8), 0, 0))
        c.staggerChildren()
        return scrollPage(c)
    }

    private fun section(c: LinearLayout, title: String, items: List<String>) {
        c.addView(ctx.sectionLabel(title))
        val card = ctx.card()
        items.forEachIndexed { i, s ->
            val row = ctx.hbox().apply { gravity = Gravity.TOP }
            row.addView(ctx.text("•", 15f, Pal.accent, bold = true), LinearLayout.LayoutParams(ctx.dp(16), WRAP))
            row.addView(ctx.text(s, 14f, Pal.text), LinearLayout.LayoutParams(0, WRAP, 1f))
            card.addView(row, lp().margins(0, if (i == 0) 0 else ctx.dp(8), 0, 0))
        }
        c.addView(card)
    }

    private fun open(url: String) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
    }
}
