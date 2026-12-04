package dev.barrosw5.rise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.isNewerVersion
import java.io.File

sealed interface UpdateUiState {
    // Nothing checked yet (or the automatic check found nothing to say)
    data object Idle : UpdateUiState

    data object Checking : UpdateUiState

    data object UpToDate : UpdateUiState

    // Only reached by a check the user asked for
    data object Failed : UpdateUiState

    // From here on there is a newer release, and these states carry it
    data class Available(val release: LatestRelease) : UpdateUiState

    data class Downloading(val release: LatestRelease, val percent: Int) : UpdateUiState

    data class ReadyToInstall(val release: LatestRelease, val apk: File) : UpdateUiState

    data class DownloadFailed(val release: LatestRelease) : UpdateUiState
}

// The newer release, in every state that knows about one (null otherwise)
val UpdateUiState.newRelease: LatestRelease?
    get() = when (this) {
        is UpdateUiState.Available -> release
        is UpdateUiState.Downloading -> release
        is UpdateUiState.ReadyToInstall -> release
        is UpdateUiState.DownloadFailed -> release
        else -> null
    }

class UpdateViewModel(
    private val repository: UpdateRepository,
    // The version installed on this phone, for example "0.2.0"
    val currentVersion: String,
    // Where the downloaded APK is saved
    private val apkFile: File
) : ViewModel() {

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    init {
        // Automatic check when the app opens
        check(manual = false)
    }

    // `manual` is true when the user tapped the button. A failed automatic check stays
    // silent (no network is normal on a phone); a failed manual one tells the user.
    fun check(manual: Boolean) {
        // Do not start a second request while one is running, or during a download
        val previous = _state.value
        if (previous is UpdateUiState.Checking || previous is UpdateUiState.Downloading) return

        // Keep the "update available" notice if we already know about it
        if (manual || previous.newRelease == null) {
            _state.value = UpdateUiState.Checking
        }

        viewModelScope.launch {
            val release = repository.fetchLatestRelease()
            _state.value = when {
                release == null -> if (manual) UpdateUiState.Failed else UpdateUiState.Idle
                // The comparison is a rule, so it lives in Rust
                isNewerVersion(release.version, currentVersion) -> UpdateUiState.Available(release)
                else -> UpdateUiState.UpToDate
            }
        }
    }

    private val _notes = MutableStateFlow<ReleaseNotesState>(ReleaseNotesState.Idle)
    val notes: StateFlow<ReleaseNotesState> = _notes.asStateFlow()

    // Loads the list of releases (when the user opens it, or taps again after a failure)
    fun loadNotes() {
        if (_notes.value is ReleaseNotesState.Loading || _notes.value is ReleaseNotesState.Loaded) return
        _notes.value = ReleaseNotesState.Loading
        viewModelScope.launch {
            val list = repository.fetchReleaseNotes(appString(R.string.language_code))
            _notes.value = if (list == null) ReleaseNotesState.Failed else ReleaseNotesState.Loaded(list)
        }
    }

    // Downloads the APK of the newer release. Also used to try again after a failure.
    fun download() {
        val current = _state.value
        if (current is UpdateUiState.Downloading) return
        val release = current.newRelease ?: return

        val apkUrl = release.apkUrl
        if (apkUrl == null) {
            _state.value = UpdateUiState.DownloadFailed(release)
            return
        }

        _state.value = UpdateUiState.Downloading(release, 0)
        viewModelScope.launch {
            val ok = repository.downloadApk(apkUrl, apkFile) { percent ->
                _state.value = UpdateUiState.Downloading(release, percent)
            }
            _state.value = if (ok) {
                UpdateUiState.ReadyToInstall(release, apkFile)
            } else {
                UpdateUiState.DownloadFailed(release)
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = riseApplication()
                UpdateViewModel(
                    repository = app.updates,
                    currentVersion = currentVersionOf(app),
                    // The cache folder: Android may clear it, which is fine for a download
                    apkFile = File(app.cacheDir, "updates/rise-update.apk")
                )
            }
        }

        // Reads versionName from the installed package (the one set in build.gradle.kts)
        private fun currentVersionOf(app: RiseApplication): String =
            app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: ""
    }
}
