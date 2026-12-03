package app.zeta.detect

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process

/**
 * Detects the app in the foreground using the official UsageStatsManager event log
 * (requires the user-granted "Usage access" special permission). Queries are incremental,
 * so each poll only reads the few events that happened since the previous one.
 */
class ForegroundDetector(private val ctx: Context) {
    private val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private var lastQuery = 0L
    private var current: String? = null
    private var currentSince = 0L
    private var pausedAt = 0L

    data class Result(val pkg: String, val since: Long)

    fun reset() { lastQuery = 0L; current = null; pausedAt = 0L }

    /** Returns the package currently in the foreground, or null if none / unknown. */
    fun poll(): Result? {
        val now = System.currentTimeMillis()
        val from = if (lastQuery == 0L) now - 30 * 60_000L else lastQuery - 1_500L
        val events = usm.queryEvents(from, now) ?: return current?.let { Result(it, currentSince) }
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            if (!events.getNextEvent(e)) break
            val pkg = e.packageName ?: continue
            when (e.eventType) {
                EVENT_RESUMED -> {
                    if (pkg != current) { current = pkg; currentSince = e.timeStamp }
                    pausedAt = 0L
                }
                EVENT_PAUSED, EVENT_STOPPED -> if (pkg == current && e.timeStamp >= currentSince) pausedAt = e.timeStamp
            }
        }
        lastQuery = now
        val cur = current ?: return null
        // Paused with no other app resumed for a while (e.g. lock screen) -> nothing in foreground.
        if (pausedAt != 0L && now - pausedAt > 3_000L) return null
        return Result(cur, currentSince)
    }

    companion object {
        private const val EVENT_RESUMED = 1   // ACTIVITY_RESUMED / MOVE_TO_FOREGROUND
        private const val EVENT_PAUSED = 2    // ACTIVITY_PAUSED / MOVE_TO_BACKGROUND
        private const val EVENT_STOPPED = 23  // ACTIVITY_STOPPED (API 29+)

        fun hasPermission(ctx: Context): Boolean {
            val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= 29)
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
