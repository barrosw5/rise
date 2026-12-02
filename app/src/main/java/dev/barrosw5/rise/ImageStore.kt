package dev.barrosw5.rise

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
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

    // What an image loader needs to show a stored path:
    // - custom exercises: a file inside the app (works offline)
    // - catalogue exercises: the public image of the free-exercise-db project, loaded when
    //   first seen and then kept in the cache. The APK does not contain these images.
    fun modelFor(path: String): Any =
        if (path.startsWith("$folder/")) {
            File(context.filesDir, path)
        } else {
            CATALOGUE_IMAGE_BASE + path
        }

    private companion object {
        const val CATALOGUE_IMAGE_BASE =
            "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/"
    }
}
