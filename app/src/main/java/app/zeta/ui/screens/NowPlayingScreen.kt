package app.zeta.ui.screens

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.zeta.R
import app.zeta.core.NowPlaying
import app.zeta.core.Prefs
import app.zeta.core.PresenceState
import app.zeta.detect.AppCatalog
import app.zeta.gateway.ActivitySpec
import app.zeta.gateway.ActivityType
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.*

/** "Now playing": the track from Telegram (or any player) becomes the Discord activity. */
class NowPlayingScreen(host: MainActivity) : Screen(host) {
    override val title = "Сейчас играет"
    override val subtitle = "Трек из Telegram и других плееров в статусе Discord"

    private lateinit var accessRow: LinearLayout
    private lateinit var previewBox: LinearLayout
    private var preview: ActivityCardView? = null

    override fun create(): View {
        val c = ctx.vbox()

        c.addView(ctx.sectionLabel("Трансляция"))
        val main = ctx.card(12)
        main.addView(ToggleRow(ctx, R.drawable.ic_notifications, "Транслировать трек",
            "Активность «Слушает»: название трека и исполнитель", Prefs.nowPlayingEnabled) { on ->
            Prefs.nowPlayingEnabled = on
            if (on && !NowPlaying.hasAccess(ctx)) openAccess()
            renderPreview()
        })
        c.addView(main)

        c.addView(ctx.sectionLabel("Доступ"))
        val acc = ctx.card(12)
        accessRow = ctx.navRow(R.drawable.ic_shield, "Доступ к медиасессиям", "") { openAccess() }
        acc.addView(accessRow)
        acc.addView(ctx.text("Android отдаёт название трека только приложениям с доступом к уведомлениям. Zeta читает данные плеера и не сохраняет текст уведомлений.", 12f, Pal.muted),
            lp().margins(0, ctx.dp(6), 0, 0))
        c.addView(acc)

        c.addView(ctx.sectionLabel("Предпросмотр"))
        val pv = ctx.card(12)
        previewBox = ctx.vbox()
        pv.addView(previewBox)
        c.addView(pv)

        onPrefs { renderPreview() }
        bind(PresenceState.nowPlaying) { renderPreview() }
        everySecond { preview?.tick() }
        c.staggerChildren()
        return scrollPage(c)
    }

    override fun onResume() {
        super.onResume()
        renderAccess()
        renderPreview()
    }

    private fun renderAccess() {
        if (!::accessRow.isInitialized) return
        val ok = NowPlaying.hasAccess(ctx)
        val sub = if (ok) "✓ Разрешено" else "Не разрешено — нажмите, чтобы включить"
        ((accessRow.getChildAt(1) as? LinearLayout)?.getChildAt(1) as? TextView)?.text = sub
    }

    private fun renderPreview() {
        if (!::previewBox.isInitialized) return
        previewBox.removeAllViews()
        preview = null
        val s = spec()
        if (s == null) {
            previewBox.addView(ctx.emptyState(R.drawable.ic_notifications, "Тишина",
                if (Prefs.nowPlayingEnabled) "Включите музыку в Telegram — трек появится здесь" else "Включите трансляцию выше"))
            return
        }
        val card = ActivityCardView(ctx)
        card.bind(s)
        previewBox.addView(card)
        preview = card
    }

    private fun spec(): ActivitySpec? {
        val t = PresenceState.nowPlaying.value ?: return null
        return ActivitySpec(
            name = AppCatalog.label(ctx, t.pkg).ifBlank { "Telegram" },
            type = ActivityType.LISTENING,
            details = t.title,
            state = t.artist ?: t.album,
            startMs = t.startMs,
        )
    }

    private fun openAccess() {
        try {
            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: Exception) {
            Toast.makeText(ctx, "Настройки → Уведомления → Доступ к уведомлениям", Toast.LENGTH_LONG).show()
        }
    }
}
