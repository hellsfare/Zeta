package app.zeta.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import android.widget.ImageView
import app.zeta.App
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Small memory+disk image cache for avatars, previews and app icons (no third-party image library). */
object ImageLoader {
    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024 / 16).toInt()
    private val mem = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val exec = Executors.newFixedThreadPool(2) { r -> Thread(r, "zeta-img").apply { isDaemon = true } }
    private const val MAX_BYTES = 6 * 1024 * 1024

    fun trim() = mem.evictAll()

    fun loadUrl(iv: ImageView, url: String?, sizePx: Int, onError: (() -> Unit)? = null) {
        if (url?.trim().isNullOrEmpty()) { iv.tag = ""; iv.setImageDrawable(null); onError?.invoke(); return }
        load(iv, url, sizePx) { bmp -> if (bmp != null) iv.setImageBitmap(bmp) else { iv.setImageDrawable(null); onError?.invoke() } }
    }

    /**
     * Loads an http(s) URL or a local `file:` path (images picked from the gallery live in app-private
     * storage) and delivers the bitmap on the UI thread. Stale results are dropped via the owner's tag.
     */
    fun load(owner: android.view.View, url: String?, sizePx: Int, cb: (Bitmap?) -> Unit) {
        val u = url?.trim().orEmpty()
        owner.tag = u
        val remote = u.startsWith("https://") || u.startsWith("http://")
        val local = u.startsWith("file:")
        if (!remote && !local) { cb(null); return }
        val key = "u:$sizePx:$u"
        mem.get(key)?.let { cb(it); return }
        val ctx = owner.context.applicationContext
        exec.execute {
            val bmp = try { if (local) decodeFile(java.io.File(u.removePrefix("file:")), sizePx) else fetch(ctx, u, sizePx) } catch (_: Exception) { null }
            if (bmp != null) mem.put(key, bmp)
            owner.post { if (owner.tag == u) cb(bmp) }
        }
    }

    /** Drops cached bitmaps for a local file that was replaced. */
    fun forget(url: String) { mem.snapshot().keys.filter { it.endsWith(":$url") }.forEach { mem.remove(it) } }

    private fun decodeFile(f: java.io.File, sizePx: Int): Bitmap? {
        if (!f.isFile) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= sizePx && o.outHeight / (sample * 2) >= sizePx) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    fun loadAppIcon(iv: ImageView, pkg: String, sizePx: Int) {
        val key = "a:$sizePx:$pkg"
        iv.tag = key
        mem.get(key)?.let { iv.setImageBitmap(it); return }
        iv.setImageDrawable(null)
        val ctx = iv.context.applicationContext
        exec.execute {
            val bmp = try {
                val d = ctx.packageManager.getApplicationIcon(pkg)
                if (d is BitmapDrawable && d.bitmap.width <= sizePx * 2) d.bitmap
                else Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).also {
                    val c = Canvas(it); d.setBounds(0, 0, sizePx, sizePx); d.draw(c)
                }
            } catch (_: Exception) { null }
            if (bmp != null) mem.put(key, bmp)
            iv.post { if (iv.tag == key && bmp != null) iv.setImageBitmap(bmp) }
        }
    }

    private fun fetch(ctx: Context, url: String, sizePx: Int): Bitmap? {
        val dir = File(ctx.cacheDir, "img").apply { mkdirs() }
        val f = File(dir, sha1(url))
        if (!f.exists() || f.length() == 0L) {
            val req = Request.Builder().url(url).build()
            App.http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return null
                val body = r.body ?: return null
                if (body.contentLength() > MAX_BYTES) return null
                val bytes = body.bytes()
                if (bytes.size > MAX_BYTES) return null
                f.writeBytes(bytes)
            }
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) { f.delete(); return null }
        var sample = 1
        while (o.outWidth / (sample * 2) >= sizePx && o.outHeight / (sample * 2) >= sizePx) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    fun clearDisk(ctx: Context) {
        File(ctx.cacheDir, "img").listFiles()?.forEach { it.delete() }
        mem.evictAll()
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
