package app.zeta.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.Base64
import app.zeta.App
import app.zeta.gateway.ApiException
import app.zeta.gateway.DiscordApi
import java.io.ByteArrayOutputStream

/**
 * Turns an image picked from the gallery into a Rich Presence art asset of the user's Discord
 * application. The picture is read through the system picker (no storage permission), centre-cropped
 * to a 1024×1024 square (Discord requires at least 512×512) and uploaded only to Discord.
 * Nothing is sent to third-party image hosts.
 */
object AssetUploader {
    private const val SIDE = 1024
    private const val MAX_BYTES = 2 * 1024 * 1024

    /** Blocking: call from a background thread. Returns the `asset:<id>` reference to store. */
    fun upload(ctx: Context, uri: Uri, appId: String): String {
        val token = Prefs.token ?: throw ApiException(401, "Сначала войдите в Discord")
        val data = encode(ctx, uri)
        val name = "zeta_" + java.lang.Long.toString(System.currentTimeMillis(), 36)
        val asset = DiscordApi(App.http).uploadAppAsset(token, appId, name, data)
        if (asset.id.isBlank()) throw ApiException(500, "Discord не вернул id картинки")
        AppLog.i("Art asset uploaded to application (${asset.name})")
        return "asset:${asset.id}"
    }

    private fun encode(ctx: Context, uri: Uri): String {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: throw ApiException(400, "Не удалось открыть файл")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ApiException(400, "Это не изображение")
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SIDE) sample *= 2
        val src = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: throw ApiException(400, "Не удалось прочитать изображение")
        val side = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val sx = (src.width - side) / 2; val sy = (src.height - side) / 2
        Canvas(out).drawBitmap(src, Rect(sx, sy, sx + side, sy + side), Rect(0, 0, SIDE, SIDE), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        if (src !== out) src.recycle()
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.PNG, 100, bos)
        var mime = "image/png"
        if (bos.size() > MAX_BYTES) { bos.reset(); out.compress(Bitmap.CompressFormat.JPEG, 90, bos); mime = "image/jpeg" }
        out.recycle()
        return "data:$mime;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }
}
