package app.zeta.ui.kit

import android.content.Context
import android.content.res.Configuration

/** How the UI chooses between the light and dark Zeta palettes. */
enum class ThemeMode(val key: String, val title: String) {
    SYSTEM("system", "Как в системе"),
    LIGHT("light", "Светлая"),
    DARK("dark", "Тёмная");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/**
 * Zeta palette: monochrome. Light = white surfaces, black accents, hairline dividers.
 * Dark = the exact inverse (black surfaces, white accents). [amoled] makes dark surfaces pure black.
 * Only presence states (online / idle / dnd, errors) keep a colour, because they carry meaning.
 */
object Pal {
    @Volatile var dark = false
    @Volatile var amoled = false

    /** Resolves [dark] from the user's choice and the current system configuration. */
    fun apply(ctx: Context, mode: ThemeMode, amoledOn: Boolean) {
        amoled = amoledOn
        dark = when (mode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
    }

    val bg get() = if (dark) (if (amoled) 0xFF000000.toInt() else 0xFF0A0A0A.toInt()) else 0xFFF7F7F7.toInt()
    val surface get() = if (dark) (if (amoled) 0xFF000000.toInt() else 0xFF131313.toInt()) else 0xFFFFFFFF.toInt()
    val surfaceHi get() = if (dark) 0xFF1E1E1E.toInt() else 0xFFF1F1F1.toInt()
    val input get() = if (dark) 0xFF181818.toInt() else 0xFFF4F4F4.toInt()
    val nav get() = if (dark) (if (amoled) 0xFF000000.toInt() else 0xFF0A0A0A.toInt()) else 0xFFFFFFFF.toInt()
    val divider get() = if (dark) 0xFF242424.toInt() else 0xFFEAEAEA.toInt()
    /** Hairline card outline. */
    val stroke get() = if (dark) 0xFF222222.toInt() else 0xFFE6E6E6.toInt()

    /** Primary accent: black on light, white on dark. */
    val accent get() = if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    /** Content drawn on top of [accent]. */
    val onAccent get() = if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    val switchOff get() = if (dark) 0xFF3A3A3A.toInt() else 0xFFCFCFCF.toInt()

    val header get() = if (dark) 0xFFF5F5F5.toInt() else 0xFF0A0A0A.toInt()
    val text get() = if (dark) 0xFFDCDCDC.toInt() else 0xFF222222.toInt()
    val muted get() = if (dark) 0xFF9A9A9A.toInt() else 0xFF6B6B6B.toInt()
    val faint get() = if (dark) 0xFF5C5C5C.toInt() else 0xFFA6A6A6.toInt()
    val grey get() = if (dark) 0xFF8A8A8A.toInt() else 0xFF7A7A7A.toInt()

    // Semantic presence colours (Discord's own status colours).
    const val green = 0xFF23A55A.toInt()
    const val yellow = 0xFFE0A21C.toInt()
    const val red = 0xFFE5383B.toInt()
    const val white = 0xFFFFFFFF.toInt()

    fun alpha(color: Int, a: Float): Int = (color and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
}

/** Global animation switch (Settings → "Анимации интерфейса"). */
object Anim {
    @Volatile var enabled = true
    fun d(ms: Long): Long = if (enabled) ms else 0L
}
