package app.zeta.core

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import app.zeta.service.NowPlayingListener

/** A track that is playing on the device right now. */
data class Track(
    val pkg: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val startMs: Long,
)

/**
 * Reads the active media session (Telegram, Spotify, any player).
 *
 * Android exposes another app's MediaSession only to a notification listener, so
 * [NowPlayingListener] must be enabled in system settings. Only the player's metadata is read;
 * notification text is never touched.
 */
object NowPlaying {
    private var lastKey: String? = null
    private var lastStart = 0L

    /** True when Zeta is enabled under Settings -> Notifications -> Device and app notifications. */
    fun hasAccess(ctx: Context): Boolean {
        val flat = try {
            Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
        } catch (_: Exception) {
            null
        } ?: return false
        val me = ComponentName(ctx, NowPlayingListener::class.java)
        return flat.split(':').any { part ->
            val c = ComponentName.unflattenFromString(part)
            c != null && c.packageName == me.packageName && c.className == me.className
        }
    }

    /** The track playing now, or null when nothing plays or access is missing. */
    @Synchronized
    fun current(ctx: Context): Track? {
        if (!hasAccess(ctx)) return null
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return null
        val sessions = try {
            msm.getActiveSessions(ComponentName(ctx, NowPlayingListener::class.java))
        } catch (e: Exception) {
            AppLog.w("Media sessions unavailable: " + e.message)
            return null
        }
        for (s in sessions) {
            val md = try { s.metadata } catch (_: Exception) { null } ?: continue
            val title = md.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
            if (title.isEmpty()) continue
            val st = try { s.playbackState } catch (_: Exception) { null }
            if (st == null || st.state != PlaybackState.STATE_PLAYING) continue
            val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim()?.ifEmpty { null }
            val album = md.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim()?.ifEmpty { null }
            return Track(s.packageName, title, artist, album, startFor(s.packageName, title, artist, st.position))
        }
        lastKey = null
        lastStart = 0L
        return null
    }

    /** Keeps the elapsed timer steady between polls for the same track. */
    private fun startFor(pkg: String, title: String, artist: String?, position: Long): Long {
        val key = pkg + "|" + title + "|" + artist
        if (key != lastKey) {
            lastKey = key
            lastStart = System.currentTimeMillis() - position.coerceAtLeast(0L)
        }
        return lastStart
    }
}
