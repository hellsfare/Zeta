package app.zeta.ui.screens

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import app.zeta.R
import app.zeta.core.ImageLoader
import app.zeta.core.Prefs
import app.zeta.core.PresenceState
import app.zeta.detect.AppCatalog
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.*

/**
 * Installed launchable apps with icon, game/app classification, live status and a per-app
 * "show in Discord" switch (off = excluded). Filters: 0 all, 1 games, 2 apps, 3 excluded.
 */
class AppsScreen(host: MainActivity, private val initialFilter: Int = 0) : Screen(host) {
    override val title = "Applications"
    override var subtitle: String? = "Загрузка списка…"
    override val actionIcon = R.drawable.ic_refresh

    private var filter = initialFilter
    private var query = ""
    private var items: List<AppCatalog.Entry> = emptyList()
    private var excluded: Set<String> = emptySet()
    private var games: Set<String> = emptySet()
    private var apps: Set<String> = emptySet()
    private lateinit var adapter: Adapter
    private lateinit var list: ListView
    private lateinit var empty: LinearLayout
    private lateinit var progress: ProgressBar

    override fun onAction() {
        if (AppCatalog.loading.value) return
        AppCatalog.refresh(ctx) { Observable_post { Toast.makeText(ctx, "Список обновлён: ${AppCatalog.entries.size}", Toast.LENGTH_SHORT).show() } }
    }

    private fun Observable_post(f: () -> Unit) = app.zeta.core.Observable.main.post(f)

    override fun create(): View {
        val root = ctx.vbox()
        val top = ctx.vbox().apply { setPadding(ctx.dp(16), ctx.dp(4), ctx.dp(16), ctx.dp(8)) }
        val searchBox = ctx.hbox().apply {
            background = rounded(Pal.input, ctx.dpf(10f)); setPadding(ctx.dp(12), 0, ctx.dp(4), 0)
        }
        searchBox.addView(ctx.icon(R.drawable.ic_search, Pal.muted, 20), LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)))
        val search = ctx.input("Поиск приложений", "").apply { background = null; setSingleLine(true) }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString()?.trim().orEmpty(); applyFilter() }
        })
        searchBox.addView(search, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(searchBox, lp().margins(0, 0, 0, ctx.dp(10)))
        val chips = ChipGroup(ctx, listOf("Все", "Игры", "Приложения", "Исключённые"), filter) { i -> filter = i; applyFilter() }
        top.addView(chips)
        root.addView(top)

        val frame = FrameLayout(ctx)
        list = ListView(ctx).apply {
            divider = null; dividerHeight = 0; selector = android.graphics.drawable.ColorDrawable(0)
            isVerticalScrollBarEnabled = false; clipToPadding = false
            setPadding(ctx.dp(16), 0, ctx.dp(16), ctx.dp(24))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        adapter = Adapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ -> adapter.getItem(pos)?.let { showDetails(it) } }
        frame.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        empty = ctx.emptyState(R.drawable.ic_search, "Ничего не найдено", "Измените фильтр или поисковый запрос.")
        frame.addView(empty, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP).apply { topMargin = ctx.dp(32) })
        progress = ProgressBar(ctx).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
        frame.addView(progress, FrameLayout.LayoutParams(ctx.dp(40), ctx.dp(40), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = ctx.dp(48) })
        root.addView(frame, LinearLayout.LayoutParams(MATCH, 0, 1f))

        AppCatalog.ensureLoaded(ctx)
        bind(AppCatalog.version) { applyFilter() }
        bind(AppCatalog.loading) { l -> progress.visibility = if (l && AppCatalog.entries.isEmpty()) View.VISIBLE else View.GONE; if (!l) applyFilter() }
        bind(PresenceState.foreground) { adapter.notifyDataSetChanged() }
        onPrefs { k ->
            if (k == Prefs.K_EXCLUDED || k == Prefs.K_MARK_GAME || k == Prefs.K_MARK_APP || k == Prefs.K_GAMES || k == Prefs.K_APPS || k == Prefs.K_ACTIVITY) applyFilter()
        }
        applyFilter()
        return root
    }

    private fun isGame(e: AppCatalog.Entry) = when (e.pkg) { in games -> true; in apps -> false; else -> e.autoGame }

    private fun applyFilter() {
        excluded = Prefs.excluded; games = Prefs.markedGames; apps = Prefs.markedApps
        val q = query.lowercase()
        val all = AppCatalog.entries.filter { !AppCatalog.isNeverShown(it.pkg) && it.pkg != ctx.packageName }
        items = all.filter { e ->
            (q.isEmpty() || e.label.lowercase().contains(q) || e.pkg.lowercase().contains(q)) && when (filter) {
                1 -> isGame(e)
                2 -> !isGame(e)
                3 -> e.pkg in excluded
                else -> true
            }
        }
        val nGames = all.count { isGame(it) }
        subtitle = if (all.isEmpty()) (if (AppCatalog.loading.value) "Загрузка списка…" else "Нет приложений")
                   else "${all.size} приложений · $nGames игр · ${all.count { it.pkg in excluded }} исключено"
        host.refreshHeader(this)
        if (::adapter.isInitialized) adapter.notifyDataSetChanged()
        if (::empty.isInitialized) empty.visibility = if (items.isEmpty() && !AppCatalog.loading.value) View.VISIBLE else View.GONE
    }

    private fun decision(e: AppCatalog.Entry): Pair<Boolean, String> = when {
        !Prefs.activityEnabled -> false to "Активность выключена"
        e.pkg in excluded -> false to "Исключено"
        isGame(e) && !Prefs.showGames -> false to "Игры скрыты"
        !isGame(e) && !Prefs.showApps -> false to "Приложения скрыты"
        else -> true to "Показывается"
    }

    private fun showDetails(e: AppCatalog.Entry) {
        val game = isGame(e)
        val opts = arrayOf(
            if (game) "Считать обычным приложением" else "Считать игрой",
            "Сбросить классификацию (авто: ${if (e.autoGame) "игра" else "приложение"})",
            if (e.pkg in excluded) "Показывать в Discord" else "Не показывать в Discord (исключить)",
            "Сведения о приложении (Android)",
        )
        AlertDialog.Builder(ctx, if (app.zeta.ui.kit.Pal.dark) R.style.Theme_Zeta_Dialog_Dark else R.style.Theme_Zeta_Dialog)
            .setTitle("${e.label}\n${e.pkg}")
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> if (game) { Prefs.markedGames = Prefs.markedGames - e.pkg; Prefs.markedApps = Prefs.markedApps + e.pkg }
                         else { Prefs.markedApps = Prefs.markedApps - e.pkg; Prefs.markedGames = Prefs.markedGames + e.pkg }
                    1 -> { Prefs.markedGames = Prefs.markedGames - e.pkg; Prefs.markedApps = Prefs.markedApps - e.pkg }
                    2 -> Prefs.setExcluded(e.pkg, e.pkg !in excluded)
                    3 -> try { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${e.pkg}"))) } catch (_: Exception) {}
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private class Holder(val icon: ImageView, val name: TextView, val sub: TextView, val badge: TextView, val sw: DiscordSwitch)

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int): AppCatalog.Entry? = items.getOrNull(position)
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v: LinearLayout
            val h: Holder
            if (convertView == null) {
                v = ctx.hbox().apply {
                    setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
                    background = ctx.ripple(rounded(Pal.surface, ctx.dpf(14f)), ctx.dpf(14f))
                    layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
                }
                val icon = ImageView(ctx)
                v.addView(icon, LinearLayout.LayoutParams(ctx.dp(42), ctx.dp(42)).margins(0, 0, ctx.dp(12), 0))
                val col = ctx.vbox()
                val nameRow = ctx.hbox()
                val name = ctx.text("", 15f, Pal.header, bold = true, lines = 1)
                nameRow.addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
                val badge = ctx.pill("", Pal.accent)
                nameRow.addView(badge, LinearLayout.LayoutParams(WRAP, WRAP).margins(ctx.dp(6), 0, 0, 0))
                col.addView(nameRow)
                val sub = ctx.text("", 12f, Pal.muted, lines = 1)
                col.addView(sub, lp().margins(0, ctx.dp(2), 0, 0))
                v.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
                val sw = DiscordSwitch(ctx)
                v.addView(sw, LinearLayout.LayoutParams(WRAP, WRAP).margins(ctx.dp(10), 0, 0, 0))
                h = Holder(icon, name, sub, badge, sw)
                // Wrapper gives vertical spacing between rounded rows.
                val wrap = FrameLayout(ctx).apply { setPadding(0, 0, 0, ctx.dp(8)); layoutParams = AbsListView.LayoutParams(MATCH, WRAP) }
                v.layoutParams = FrameLayout.LayoutParams(MATCH, WRAP)
                wrap.addView(v)
                wrap.tag = h
                v.isDuplicateParentStateEnabled = false
                v.setOnClickListener { (wrap.getTag(R.id.vp_entry) as? AppCatalog.Entry)?.let { showDetails(it) } }
                return bindRow(wrap, h, position)
            }
            return bindRow(convertView, convertView.tag as Holder, position)
        }

        private fun bindRow(wrap: View, h: Holder, position: Int): View {
            val e = items[position]
            wrap.setTag(R.id.vp_entry, e)
            h.name.text = e.label
            ImageLoader.loadAppIcon(h.icon, e.pkg, ctx.dp(42))
            val game = isGame(e)
            h.badge.setPill(if (game) "Игра" else "Прил.", if (game) Pal.accent else Pal.grey)
            val fg = PresenceState.foreground.value
            val (shown, reason) = decision(e)
            val activeNow = fg?.pkg == e.pkg && PresenceState.serviceRunning.value
            h.sub.text = if (activeNow) "● Активно сейчас · $reason" else reason
            h.sub.setTextColor(when { activeNow && shown -> Pal.green; shown -> Pal.muted; else -> Pal.faint })
            h.sw.onChange = null
            h.sw.setChecked(e.pkg !in excluded, animate = false)
            h.sw.contentDescription = "Показывать ${e.label} в Discord"
            h.sw.onChange = { on -> Prefs.setExcluded(e.pkg, !on) }
            return wrap
        }
    }
}
