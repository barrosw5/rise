package dev.barrosw5.rise

import android.app.Application

// Created once when the process starts, before any screen.
// It owns the single RiseRepository, so every screen shares the same database connection.
class RiseApplication : Application() {

    // `by lazy` builds it the first time it is used. Only the path is stored here;
    // the database itself is opened later, on Dispatchers.IO.
    val settings: SettingsRepository by lazy { SettingsRepository(this) }

    val imageStore: ImageStore by lazy { ImageStore(this) }

    val restTimer: RestTimer by lazy { RestTimer(this) }

    val repository: RiseRepository by lazy {
        val dbFile = getDatabasePath("rise.db")
        dbFile.parentFile?.mkdirs()
        RiseRepository(dbFile.absolutePath)
    }
}
