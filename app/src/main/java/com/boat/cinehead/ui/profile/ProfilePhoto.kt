package com.boat.cinehead.ui.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.max

/**
 * Profile photo (17 Dec 2026). The account server has no photo field, so the photo stays on this
 * phone only: one downscaled JPEG in the app's private files (never backed up, see backup_rules),
 * deleted on logout / account delete. Picked with Android's photo picker or taken with the system
 * camera app: CineHead needs no storage or camera permission for either.
 */
object ProfilePhoto {
    private const val TAG = "ProfilePhoto"
    private const val MAX_SIDE = 512

    private fun file(context: Context) = File(context.applicationContext.filesDir, "profile/photo.jpg")

    /** Bumped on every change so the screens re-read the file. */
    @Volatile var version: Int = 0
        private set

    fun exists(context: Context) = file(context).isFile

    fun load(context: Context): Bitmap? {
        val f = file(context)
        if (!f.isFile) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    /** A fresh temporary file (cache/camera/) for the camera app to write into, as a content Uri. */
    fun newCameraUri(context: Context): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val shot = File(dir, "shot_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.photos", shot)
    }

    /** Reads [uri] (picker or camera), downscales it to [MAX_SIDE] and saves it. False if unreadable. */
    fun save(context: Context, uri: Uri): Boolean {
        val bitmap = runCatching { decode(context, uri) }
            .onFailure { android.util.Log.w(TAG, "photo not readable: ${it.javaClass.simpleName}") }
            .getOrNull() ?: return false
        val f = file(context)
        f.parentFile?.mkdirs()
        val ok = runCatching {
            f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        }.isSuccess
        bitmap.recycle()
        clearCameraShots(context)
        if (ok) version++
        return ok
    }

    fun delete(context: Context) {
        file(context).delete()
        clearCameraShots(context)
        version++
    }

    private fun clearCameraShots(context: Context) {
        File(context.cacheDir, "camera").listFiles()?.forEach { it.delete() }
    }

    private fun decode(context: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder applies the photo's rotation (EXIF) itself.
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val side = max(info.size.width, info.size.height)
                if (side > MAX_SIDE) {
                    val scale = MAX_SIDE.toFloat() / side
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        // Android 8.x: sample down while decoding, then scale to MAX_SIDE.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val side = max(raw.width, raw.height)
        if (side <= MAX_SIDE) return raw
        val scale = MAX_SIDE.toFloat() / side
        val scaled = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { setScale(scale, scale) }, true)
        if (scaled != raw) raw.recycle()
        return scaled
    }
}
