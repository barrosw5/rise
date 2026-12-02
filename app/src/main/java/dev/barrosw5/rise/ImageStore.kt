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

    // Turns a stored relative path back into a real file (for showing the image later)
    fun fileFor(relativePath: String): File = File(context.filesDir, relativePath)
}
