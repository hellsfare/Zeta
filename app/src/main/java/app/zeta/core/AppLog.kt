package app.zeta.core

import android.util.Log
import app.zeta.gateway.GwLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** In-memory ring buffer of recent events, shown in Settings → Diagnostics. Never stores tokens. */
object AppLog : GwLog {
    private const val MAX = 200
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    val revision = Observable(0)

    override fun log(level: Char, message: String) {
        val safe = redact(message)
        when (level) {
            'E' -> Log.e("Zeta", safe)
            'W' -> Log.w("Zeta", safe)
            else -> Log.i("Zeta", safe)
        }
        synchronized(lines) {
            lines.addLast("${fmt.format(Date())} $level  $safe")
            while (lines.size > MAX) lines.removeFirst()
        }
        revision.set(revision.value + 1)
    }

    fun i(m: String) = log('I', m)
    fun w(m: String) = log('W', m)
    fun e(m: String) = log('E', m)

    fun dump(): String = synchronized(lines) { lines.joinToString("\n") }

    fun clear() {
        synchronized(lines) { lines.clear() }
        revision.set(revision.value + 1)
    }

    private val tokenLike = Regex("[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{20,}")
    private fun redact(s: String) = tokenLike.replace(s, "[token]")
}
