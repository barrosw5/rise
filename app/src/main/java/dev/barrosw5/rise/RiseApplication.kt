package dev.barrosw5.rise

import android.app.Application
import android.content.Context

// Created once when the process starts, before any screen.
// It owns the single RiseRepository, so every screen shares the same database connection.
class RiseApplication : Application() {

    companion object {
        // Lets code that has no Context (ViewModels) reach the texts in the chosen language
        lateinit var instance: RiseApplication
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    // A Context that reads texts, dates and numbers in the language chosen in the Profile
    fun localized(): Context = LocaleHelper.wrap(this)

    // `by lazy` builds it the first time it is used. Only the path is stored here;
    // the database itself is opened later, on Dispatchers.IO.
    val settings: SettingsRepository by lazy { SettingsRepository(this) }

    val imageStore: ImageStore by lazy { ImageStore(this) }

    val restTimer: RestTimer by lazy { RestTimer(this) }

    val setTimer: SetTimer by lazy { SetTimer(this) }

    val updates: UpdateRepository by lazy { UpdateRepository() }

    val repository: RiseRepository by lazy {
        val dbFile = getDatabasePath("rise.db")
        dbFile.parentFile?.mkdirs()
        RiseRepository(dbFile.absolutePath)
    }

    // The routine file the user just picked or opened, until the import screen reads it.
    // Kept here and not in the route, because the address of a file is long and has slashes.
    var pendingRoutineUri: android.net.Uri? = null

    // Makes and reads the `.workout` files (zip + images) around what Rust exports and imports
    val routineShare: RoutineShare by lazy { RoutineShare(this, repository, imageStore) }
}
