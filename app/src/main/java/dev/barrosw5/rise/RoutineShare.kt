package dev.barrosw5.rise

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.rise_core.RoutinePreview
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// A routine file (`.workout`) is a zip with `routine.json` and the images of the custom
// exercises (`exercise_images/<name>.jpg`). Rust decides what is in the JSON and checks it;
// this class only puts files in and out of the zip, and gives the images a place in the app.
// The name of the app is not in the file, so renaming the app never breaks old files.
class RoutineShare(
    private val context: Context,
    private val repository: RiseRepository,
    private val images: ImageStore
) {

    // Builds the file in the cache folder and returns it, ready to be shared
    suspend fun createFile(templateId: Long, templateName: String): File =
        withContext(Dispatchers.IO) {
            val export = repository.exportRoutine(templateId)

            val folder = File(context.cacheDir, SHARE_FOLDER)
            folder.mkdirs()
            // Only the last file is needed: drop the old ones
            folder.listFiles()?.forEach { it.delete() }

            val file = File(folder, safeFileName(templateName) + EXTENSION)
            ZipOutputStream(file.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(JSON_ENTRY))
                zip.write(export.json.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                for (path in export.imagePaths) {
                    val bytes = images.encodeForSharing(path) ?: continue
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            file
        }

    // Reads a file that arrived and asks Rust what is in it. Nothing is saved yet.
    suspend fun open(uri: Uri): RoutinePackage = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: throw BadRoutineFile()
        var json: String? = null
        val found = mutableMapOf<String, ByteArray>()
        try {
            ZipInputStream(input.buffered()).use { zip ->
                var entries = 0
                var total = 0L
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++entries > MAX_ENTRIES) throw BadRoutineFile()
                    if (entry.isDirectory) continue
                    val isJson = entry.name == JSON_ENTRY
                    // Anything else in the zip is ignored
                    if (!isJson && !entry.name.startsWith("$IMAGE_FOLDER/")) continue

                    val bytes = zip.readAtMost(if (isJson) MAX_JSON_BYTES else MAX_IMAGE_BYTES)
                        ?: throw BadRoutineFile()
                    total += bytes.size
                    if (total > MAX_TOTAL_BYTES) throw BadRoutineFile()
                    if (isJson) json = String(bytes, Charsets.UTF_8) else found[entry.name] = bytes
                }
            }
        } catch (e: IOException) {
            // Also covers a file that is not a zip, or is cut short
            throw BadRoutineFile()
        }
        val text = json ?: throw BadRoutineFile()
        RoutinePackage(text, found, repository.previewRoutine(text))
    }

    // Saves the images in the app and creates the routine. Returns the id of the new routine.
    // If something fails, the images already saved are removed.
    suspend fun import(pkg: RoutinePackage): Long = withContext(Dispatchers.IO) {
        val saved = mutableMapOf<String, String>()
        try {
            for (path in pkg.preview.imagePaths) {
                val bytes = pkg.images[path] ?: continue
                saved[path] = images.importShared(bytes) ?: continue
            }
            repository.importRoutine(pkg.json, saved)
        } catch (e: Exception) {
            saved.values.forEach { images.delete(it) }
            throw e
        }
    }

    // "Arms & Shoulders" -> "Arms_Shoulders": only safe characters in the name of the file
    private fun safeFileName(name: String): String {
        val cleaned = name.map { if (it.isLetterOrDigit() && it.code < 128) it else '_' }
            .joinToString("")
            .replace(Regex("_+"), "_")
            .trim('_')
            .take(40)
        return cleaned.ifEmpty { "routine" }
    }

    // Reads the whole entry, or null if it is bigger than `limit` (a zip can lie about its size)
    private fun InputStream.readAtMost(limit: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            if (out.size() + read > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private companion object {
        const val SHARE_FOLDER = "shared"
        const val EXTENSION = ".workout"
        const val JSON_ENTRY = "routine.json"
        const val IMAGE_FOLDER = "exercise_images"

        // Limits for a file from outside
        const val MAX_ENTRIES = 200
        const val MAX_JSON_BYTES = 1_000_000
        const val MAX_IMAGE_BYTES = 3_000_000
        const val MAX_TOTAL_BYTES = 20_000_000L
    }
}

// What was read from a file: the JSON, the images by their name in the file, and Rust's preview
class RoutinePackage(
    val json: String,
    val images: Map<String, ByteArray>,
    val preview: RoutinePreview
)

// The file is not a routine made by this app (not a zip, too big, or without `routine.json`)
class BadRoutineFile : Exception()

// Opens the system share sheet for a routine file. The file is given through the FileProvider,
// so the other app can read just that file (see res/xml/file_paths.xml).
fun shareRoutineFile(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        // A generic type, so every app (messages, Bluetooth, Quick Share) accepts the file
        type = "application/octet-stream"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, appString(R.string.share_chooser)))
}
