package dev.barrosw5.rise

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// The newest release published on GitHub
data class LatestRelease(
    val version: String, // the tag, for example "v0.3.0"
    val pageUrl: String, // the release page, to open in the browser
    val apkUrl: String?, // the APK attached to the release (null if there is none)
)

// Asks GitHub which release is the latest, and downloads its APK. The repo is public, so no
// token is needed, and nothing about the user is sent.
class UpdateRepository {

    // Returns null when there is no network or the answer is not usable.
    // It never throws for those cases, so the app works normally offline.
    suspend fun fetchLatestRelease(): LatestRelease? = withContext(Dispatchers.IO) {
        val connection = URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/vnd.github+json")

            // 200 means OK. Anything else (404, rate limit...) is treated as "no answer".
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return@withContext null
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            LatestRelease(
                version = json.getString("tag_name"),
                pageUrl = json.getString("html_url"),
                apkUrl = findApkUrl(json),
            )
        } catch (e: IOException) {
            // No network, timeout, connection dropped...
            null
        } catch (e: JSONException) {
            // The answer was not the JSON we expected
            null
        } finally {
            connection.disconnect()
        }
    }

    // Every published release, newest first, for the "Release notes" list. Null when there is no
    // network or the answer is not usable. `language` ("pt" or "en") picks the text of each one.
    suspend fun fetchReleaseNotes(language: String): List<ReleaseNote>? = withContext(Dispatchers.IO) {
        val connection = URL(RELEASES_URL).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return@withContext null
            }
            val array = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            buildList {
                for (i in 0 until array.length()) {
                    val json = array.getJSONObject(i)
                    if (json.optBoolean("draft")) continue
                    add(
                        ReleaseNote(
                            tag = json.getString("tag_name"),
                            title = json.optString("name"),
                            body = releaseBodyFor(json.optString("body"), language),
                        )
                    )
                }
            }
        } catch (e: IOException) {
            null
        } catch (e: JSONException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    // The release lists its attached files in "assets". We want the one that ends in ".apk".
    private fun findApkUrl(json: JSONObject): String? {
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.optString("name").endsWith(".apk")) {
                return asset.optString("browser_download_url").ifEmpty { null }
            }
        }
        return null
    }

    // Saves the APK into `target`, calling `onProgress` with 0..100 while it downloads.
    // Returns false if anything goes wrong. The file is written under another name first and
    // renamed at the end, so a download that stops halfway is never mistaken for a good APK.
    suspend fun downloadApk(url: String, target: File, onProgress: (Int) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            val partial = File(target.path + ".part")
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = DOWNLOAD_TIMEOUT_MS
                // GitHub answers with a redirect to the real file; HttpURLConnection follows it
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext false
                }

                val total = connection.contentLengthLong
                target.parentFile?.mkdirs()
                connection.inputStream.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var done = 0L
                        var lastPercent = -1
                        while (true) {
                            // Lets the download stop if the coroutine is cancelled
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            done += read
                            if (total > 0) {
                                val percent = (done * 100 / total).toInt()
                                // Only report when the number changes
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }

                target.delete()
                partial.renameTo(target)
            } catch (e: IOException) {
                partial.delete()
                false
            } finally {
                connection.disconnect()
            }
        }

    private companion object {
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/barrosw5/rise/releases/latest"
        const val RELEASES_URL = "https://api.github.com/repos/barrosw5/rise/releases?per_page=30"
        const val TIMEOUT_MS = 5_000
        // While downloading, the connection may pause longer between pieces
        const val DOWNLOAD_TIMEOUT_MS = 20_000
        const val BUFFER_SIZE = 8 * 1024
    }
}
