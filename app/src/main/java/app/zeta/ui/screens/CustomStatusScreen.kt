package app.zeta.ui.screens

import android.app.AlertDialog
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import app.zeta.App
import app.zeta.R
import app.zeta.core.AssetUploader
import app.zeta.core.CustomRpc
import app.zeta.core.Prefs
import app.zeta.gateway.ActivitySpec
import app.zeta.gateway.ActivityType
import app.zeta.gateway.DiscordApi
import app.zeta.ui.MainActivity
import app.zeta.ui.Screen
import app.zeta.ui.kit.*
import kotlin.concurrent.thread

/**
 * Editor for one custom Rich Presence activity: name, type, details, state, images (link, gallery
 * upload to the app's art assets, or an existing art asset), buttons, timer, member-list line and an
 * optional per-activity Application ID. [editId] = null creates a new activity.
 */
class CustomStatusScreen(host: MainActivity, private val editId: String?) : Screen(host) {
    private val base: CustomRpc = Prefs.customById(editId) ?: CustomRpc()
    private val isNew = Prefs.customById(editId) == null
    override val title = if (isNew) "Новая активность" else "Активность"
    override val subtitle = "Rich Presence в профиле Discord"

    private var dirty = false
    private var savedOnce = !isNew
    private lateinit var preview: ActivityCardView
    private lateinit var errors: android.widget.TextView
    private lateinit var appIdNote: android.widget.TextView
    private var type = ActivityType.PLAYING
    private var timer = 1
    private var statusDisplay = 0
    private val f = HashMap<String, EditText>()

    override fun create(): View {
        val c = ctx.vbox()
        type = base.type; timer = base.timerMode; statusDisplay = base.statusDisplay

        val onCard = ctx.card(12)
        lateinit var onRow: ToggleRow
        onRow = ToggleRow(ctx, R.drawable.ic_bolt, "Показывать в Discord", "Можно включить сразу несколько активностей", isNew || base.enabled) { on ->
            if (on && !save(quiet = true)) {
                onRow.switch.setChecked(false, animate = true)
                Toast.makeText(ctx, "Заполните поля и исправьте ошибки ниже", Toast.LENGTH_SHORT).show()
            } else if (savedOnce) Prefs.setCustomActive(base.id, on)
        }
        onCard.addView(onRow)
        c.addView(onCard)

        c.addView(ctx.sectionLabel("Предпросмотр"))
        val pv = ctx.card()
        preview = ActivityCardView(ctx)
        pv.addView(preview)
        c.addView(pv)

        c.addView(ctx.sectionLabel("Тип"))
        val typeCard = ctx.card()
        typeCard.addView(ChipGroup(ctx, ActivityType.ALL.map { CustomRpc.typeTitle(it) }, ActivityType.ALL.indexOf(type).coerceAtLeast(0)) { i -> type = ActivityType.ALL[i]; changed() })
        c.addView(typeCard)

        c.addView(ctx.sectionLabel("Текст"))
        val texts = ctx.card()
        field(texts, "name", "Название *", "Например: Minecraft", base.name, 128)
        field(texts, "details", "Описание (строка 1)", "Например: Строю замок", base.details, 128)
        field(texts, "state", "Состояние (строка 2)", "Например: В группе 2 из 4", base.state, 128)
        texts.addView(ctx.text("Что видно в списке участников", 12f, Pal.muted, bold = true), lp().margins(0, 0, 0, ctx.dp(6)))
        texts.addView(Segmented(ctx, CustomRpc.STATUS_DISPLAY_TITLES, statusDisplay.coerceIn(0, 2)) { i -> statusDisplay = i; changed() })
        c.addView(texts)

        c.addView(ctx.sectionLabel("Картинки"))
        val img = ctx.card()
        img.addView(ctx.text("Ссылка https://, картинка из галереи (загружается в ассеты вашего приложения Discord) или готовый ассет приложения.", 12f, Pal.muted), lp().margins(0, 0, 0, ctx.dp(10)))
        imageBlock(img, "largeImage", "Большая картинка", "https://…/image.png", base.largeImage)
        field(img, "largeText", "Подсказка к большой картинке", "Текст при наведении", base.largeText, 128)
        imageBlock(img, "smallImage", "Маленькая картинка (значок)", "https://…/icon.png", base.smallImage)
        field(img, "smallText", "Подсказка к значку", "Текст при наведении", base.smallText, 128)
        appIdNote = ctx.text("", 12f, Pal.yellow)
        img.addView(appIdNote)
        c.addView(img)

        c.addView(ctx.sectionLabel("Кнопки (до 2)"))
        val btns = ctx.card()
        btns.addView(ctx.text("Discord показывает кнопки другим пользователям; в своём профиле вы их можете не видеть.", 12f, Pal.muted), lp().margins(0, 0, 0, ctx.dp(10)))
        field(btns, "b1l", "Кнопка 1 — текст", "Например: Мой сайт", base.button1Label, 32)
        field(btns, "b1u", "Кнопка 1 — ссылка", "https://…", base.button1Url, 512)
        field(btns, "b2l", "Кнопка 2 — текст", "", base.button2Label, 32)
        field(btns, "b2u", "Кнопка 2 — ссылка", "https://…", base.button2Url, 512)
        c.addView(btns)

        c.addView(ctx.sectionLabel("Таймер"))
        val tCard = ctx.card(12)
        tCard.addView(ToggleRow(ctx, R.drawable.ic_timer, "Показывать длительность", "Discord считает время с момента включения активности", timer == 1) { on -> timer = if (on) 1 else 0; changed() })
        c.addView(tCard)

        c.addView(ctx.sectionLabel("Приложение Discord"))
        val appCard = ctx.card()
        appCard.addView(ctx.text("Необязательно. Свой Application ID для этой активности — например, отдельное приложение с ассетами. Пусто = ID из настроек.", 12f, Pal.muted), lp().margins(0, 0, 0, ctx.dp(10)))
        field(appCard, "appId", "Application ID", Prefs.applicationId.ifBlank { "1234567890123456789" }, base.applicationId, 20)
        f["appId"]?.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        c.addView(appCard)

        errors = ctx.text("", 13f, Pal.red).apply { visibility = View.GONE }
        c.addView(errors, lp().margins(ctx.dp(4), ctx.dp(12), 0, ctx.dp(10)))
        val actions = ctx.hbox()
        actions.addView(ctx.button("Сохранить", BtnStyle.PRIMARY, R.drawable.ic_check) { if (save(quiet = false)) host.pop() }, LinearLayout.LayoutParams(0, WRAP, 1f).margins(0, 0, ctx.dp(8), 0))
        actions.addView(ctx.button(if (isNew) "Отмена" else "Удалить", if (isNew) BtnStyle.SECONDARY else BtnStyle.DANGER, if (isNew) R.drawable.ic_close else R.drawable.ic_delete) {
            if (isNew && !savedOnce) { dirty = false; host.pop() } else confirmDelete()
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        c.addView(actions)

        renderNote()
        onPrefs { k -> if (k == Prefs.K_APP_ID) { renderNote(); renderPreview() } }
        renderPreview()
        everySecond { preview.tick() }
        c.staggerChildren()
        dirty = false
        return scrollPage(c)
    }

    private fun appId(): String = v("appId").ifEmpty { Prefs.applicationId.trim() }

    private fun renderNote() {
        val missing = appId().isBlank()
        appIdNote.text = if (missing) "⚠ Application ID не задан — Discord не покажет картинки (только здесь, в предпросмотре)." else ""
        appIdNote.visibility = if (missing) View.VISIBLE else View.GONE
    }

    private fun field(parent: LinearLayout, key: String, label: String, hint: String, value: String, max: Int) {
        parent.addView(ctx.text(label, 12f, Pal.muted, bold = true), lp().margins(0, 0, 0, ctx.dp(6)))
        val e = ctx.input(hint, value, maxLen = max)
        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { changed(); if (key == "appId" && ::appIdNote.isInitialized) renderNote() }
        })
        f[key] = e
        parent.addView(e, lp().margins(0, 0, 0, ctx.dp(12)))
    }

    /** Image field + source buttons (gallery upload, app assets, Discord avatar, clear). */
    private fun imageBlock(parent: LinearLayout, key: String, label: String, hint: String, value: String) {
        field(parent, key, label, hint, value, 512)
        val row1 = ctx.hbox()
        row1.addView(ctx.button("Из галереи", BtnStyle.SECONDARY, R.drawable.ic_image) { fromGallery(key) }, LinearLayout.LayoutParams(0, WRAP, 1f).margins(0, 0, ctx.dp(8), 0))
        row1.addView(ctx.button("Ассеты", BtnStyle.SECONDARY, R.drawable.ic_apps) { fromAssets(key) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        parent.addView(row1, lp().margins(0, 0, 0, ctx.dp(8)))
        val row2 = ctx.hbox()
        row2.addView(ctx.button("Мой аватар", BtnStyle.GHOST, R.drawable.ic_person) { useAvatar(key) }, LinearLayout.LayoutParams(0, WRAP, 1f).margins(0, 0, ctx.dp(8), 0))
        row2.addView(ctx.button("Очистить", BtnStyle.GHOST, R.drawable.ic_close) { f[key]?.setText("") }, LinearLayout.LayoutParams(0, WRAP, 1f))
        parent.addView(row2, lp().margins(0, 0, 0, ctx.dp(14)))
    }

    private fun requireAppId(): String? {
        val id = appId()
        if (CustomRpc.SNOWFLAKE.matches(id)) return id
        AlertDialog.Builder(ctx).setTitle("Нужен Application ID")
            .setMessage("Картинки Rich Presence хранятся в приложении Discord. Создайте своё приложение в Developer Portal и укажите его ID в настройках или в этой активности.")
            .setPositiveButton("Открыть портал") { _, _ ->
                try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://discord.com/developers/applications"))) } catch (_: Exception) {}
            }
            .setNegativeButton("Закрыть", null).show()
        return null
    }

    private fun fromGallery(key: String) {
        val id = requireAppId() ?: return
        if (Prefs.token == null) { Toast.makeText(ctx, "Сначала войдите в Discord", Toast.LENGTH_SHORT).show(); return }
        host.pickImage { uri ->
            if (uri == null) return@pickImage
            Toast.makeText(ctx, "Загружаю картинку в ассеты приложения…", Toast.LENGTH_SHORT).show()
            val appCtx = ctx.applicationContext
            thread(name = "zeta-upload") {
                val res = runCatching { AssetUploader.upload(appCtx, uri, id) }
                host.runOnUiThread {
                    if (host.isFinishing || host.isDestroyed) return@runOnUiThread
                    res.onSuccess { ref -> f[key]?.setText(ref); Toast.makeText(ctx, "Готово. Discord может обновлять новые ассеты несколько минут.", Toast.LENGTH_LONG).show() }
                        .onFailure { e -> AlertDialog.Builder(ctx).setTitle("Не удалось загрузить").setMessage(e.message ?: "Ошибка сети").setPositiveButton("OK", null).show() }
                }
            }
        }
    }

    private fun fromAssets(key: String) {
        val id = requireAppId() ?: return
        thread(name = "zeta-assets-list") {
            val res = runCatching { DiscordApi(App.http).listAppAssets(id) }
            host.runOnUiThread {
                if (host.isFinishing || host.isDestroyed) return@runOnUiThread
                res.onSuccess { list ->
                    if (list.isEmpty()) {
                        AlertDialog.Builder(ctx).setTitle("Ассетов нет").setMessage("У приложения нет картинок Rich Presence. Загрузите их кнопкой «Из галереи» или в Developer Portal → Rich Presence → Art Assets.").setPositiveButton("OK", null).show()
                    } else {
                        AlertDialog.Builder(ctx).setTitle("Ассеты приложения")
                            .setItems(list.map { it.name }.toTypedArray()) { _, i -> f[key]?.setText("asset:${list[i].id}") }
                            .setNegativeButton("Отмена", null).show()
                    }
                }.onFailure { e -> Toast.makeText(ctx, "Не удалось получить ассеты: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun v(k: String) = f[k]?.text?.toString()?.trim().orEmpty()

    private fun collect() = base.copy(
        name = v("name"), type = type, details = v("details"), state = v("state"),
        largeImage = v("largeImage"), largeText = v("largeText"), smallImage = v("smallImage"), smallText = v("smallText"),
        button1Label = v("b1l"), button1Url = v("b1u"), button2Label = v("b2l"), button2Url = v("b2u"), timerMode = timer,
        applicationId = v("appId"), statusDisplay = statusDisplay,
    )

    private fun changed() {
        dirty = true
        if (::preview.isInitialized) renderPreview()
        if (::errors.isInitialized && errors.visibility == View.VISIBLE) {
            val p = collect().validate(); if (p.isEmpty()) errors.visibility = View.GONE else showErrors(p)
        }
    }

    private fun renderPreview() {
        val r = collect()
        val since = if (r.enabled) r.since else System.currentTimeMillis()
        val app = appId()
        preview.bind(ActivitySpec(
            name = r.name.ifBlank { "Название активности" }, type = r.type,
            details = r.details.ifBlank { null }, state = r.state.ifBlank { null },
            startMs = if (r.timerMode == 1) since else null,
            buttons = r.buttons(),
            localLargeUrl = CustomRpc.previewUrl(r.largeImage, app),
            localSmallUrl = CustomRpc.previewUrl(r.smallImage, app),
        ))
    }

    private fun showErrors(p: List<String>) {
        errors.text = p.joinToString("\n") { "• $it" }
        errors.visibility = View.VISIBLE
    }

    private fun save(quiet: Boolean): Boolean {
        var r = collect()
        val p = r.validate()
        if (p.isNotEmpty()) { showErrors(p); if (!quiet) Toast.makeText(ctx, "Исправьте ошибки", Toast.LENGTH_SHORT).show(); return false }
        errors.visibility = View.GONE
        // A new activity is shown right away after its first save.
        if (!savedOnce) r = r.copy(enabled = true, since = System.currentTimeMillis())
        else Prefs.customById(base.id)?.let { cur -> r = r.copy(enabled = cur.enabled, since = cur.since) }
        Prefs.saveCustom(r)
        if (!savedOnce && !Prefs.customEnabled) Prefs.customEnabled = true
        savedOnce = true
        dirty = false
        if (!quiet) Toast.makeText(ctx, if (r.enabled && Prefs.customEnabled) "Сохранено и отправлено в Discord" else "Сохранено", Toast.LENGTH_SHORT).show()
        return true
    }

    private fun useAvatar(key: String) {
        val u = Prefs.user
        val url = u?.avatarUrl(512)
        if (url == null) { Toast.makeText(ctx, if (u == null) "Сначала войдите в Discord" else "У аккаунта нет своего аватара", Toast.LENGTH_SHORT).show(); return }
        f[key]?.setText(url)
    }

    private fun confirmDelete() {
        AlertDialog.Builder(ctx).setTitle("Удалить активность?")
            .setMessage("«${v("name").ifBlank { "Без названия" }}» исчезнет из Discord и из списка.")
            .setPositiveButton("Удалить") { _, _ ->
                Prefs.deleteCustom(base.id)
                dirty = false
                host.pop()
            }
            .setNegativeButton("Отмена", null).show()
    }

    override fun onPause() { super.onPause(); autoSave() }
    override fun onDestroy() { autoSave() }

    /** Saves valid edits of an existing activity when leaving the editor so nothing typed is lost. */
    private fun autoSave() { if (dirty && savedOnce && ::errors.isInitialized && collect().validate().isEmpty()) save(quiet = true) }
}
