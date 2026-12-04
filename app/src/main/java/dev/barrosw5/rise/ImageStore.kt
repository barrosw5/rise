package dev.barrosw5.rise

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID

// Keeps the images of custom exercises inside the app's private storage.
// Rust only stores the relative path (e.g. "exercise_images/<id>.jpg"), never the image itself.
class ImageStore(private val context: Context) {

    private val folder = "exercise_images"

    // Copies the picked image into the app and returns its relative path.
    // A copy is needed because the picker's Uri stops working after a while.
    suspend fun import(uri: Uri): String = withContext(Dispatchers.IO) {
        val relativePath = "$folder/${UUID.randomUUID()}.jpg"
        val target = File(context.filesDir, relativePath)
        target.parentFile?.mkdirs()

        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not read the image")
        input.use { source ->
            target.outputStream().use { out -> source.copyTo(out) }
        }
        relativePath
    }

    // Used to clean up copies when the exercise could not be saved
    suspend fun delete(relativePath: String) = withContext(Dispatchers.IO) {
        File(context.filesDir, relativePath).delete()
    }

    // A smaller copy of a stored image, to put in a shared routine: at most 800 px on the
    // longest side, as JPEG, turned the right way up. Null if the file is missing or unreadable.
    suspend fun encodeForSharing(relativePath: String): ByteArray? = withContext(Dispatchers.IO) {
        val file = File(context.filesDir, relativePath)
        if (!file.isFile) return@withContext null
        val bitmap = decodeScaled({ file.inputStream() }, SHARE_MAX_SIDE) ?: return@withContext null
        val upright = rotateByExif(bitmap, readOrientation(file))
        toJpeg(upright, SHARE_QUALITY)
    }

    // Saves an image that came inside a routine file and returns its new relative path.
    // The bytes come from outside, so they are decoded and written again as a fresh, small JPEG:
    // anything that is not a real image is refused (null).
    suspend fun importShared(bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        val bitmap = decodeScaled({ ByteArrayInputStream(bytes) }, IMPORT_MAX_SIDE)
            ?: return@withContext null
        val relativePath = "$folder/${UUID.randomUUID()}.jpg"
        val target = File(context.filesDir, relativePath)
        target.parentFile?.mkdirs()
        target.writeBytes(toJpeg(bitmap, IMPORT_QUALITY))
        relativePath
    }

    // What an image loader needs to show a stored path:
    // - custom exercises: a file inside the app (works offline)
    // - catalogue exercises: the pictures of the free-exercise-db project, which are inside the
    //   APK (app/src/main/assets/exercises), so they show at once and work offline
    fun modelFor(path: String): Any =
        if (path.startsWith("$folder/")) {
            File(context.filesDir, path)
        } else {
            // Coil reads this address from the APK's assets
            CATALOGUE_ASSET_BASE + path
        }

    // Reads an image at a smaller size, so a big photo never fills the memory:
    // first only its size, then the picture itself, reduced by a power of two.
    private fun decodeScaled(source: () -> InputStream, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        source().use { BitmapFactory.decodeStream(it, null, bounds) }
        val width = bounds.outWidth
        val height = bounds.outHeight
        // Not an image, or absurdly big (a file from outside can claim anything)
        if (width <= 0 || height <= 0 || width > MAX_PIXELS_PER_SIDE || height > MAX_PIXELS_PER_SIDE) {
            return null
        }

        var sample = 1
        while (maxOf(width, height) / sample > maxSide * 2) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = source().use { BitmapFactory.decodeStream(it, null, options) } ?: return null

        val longest = maxOf(decoded.width, decoded.height)
        if (longest <= maxSide) return decoded
        val scale = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun readOrientation(file: File): Int = try {
        ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (e: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    // Re-encoding drops the EXIF tag, so the turn it asked for has to be done on the pixels
    private fun rotateByExif(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun toJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    private companion object {
        const val CATALOGUE_ASSET_BASE = "file:///android_asset/exercises/"

        // Images inside a shared routine are kept small, so the file is quick to send
        const val SHARE_MAX_SIDE = 800
        const val SHARE_QUALITY = 80

        // Images that arrive are kept a little bigger (the phone that sent them chose the size)
        const val IMPORT_MAX_SIDE = 1600
        const val IMPORT_QUALITY = 85

        // Bigger than this is refused before decoding anything
        const val MAX_PIXELS_PER_SIDE = 10_000
    }
}
