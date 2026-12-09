package dev.barrosw5.rise

import android.net.Uri
import androidx.lifecycle.ViewModel
import dev.barrosw5.rise.ui.theme.Accent
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.BodyWeightEntry
import uniffi.rise_core.DumbbellWeightMode
import uniffi.rise_core.Sex
import uniffi.rise_core.StoreException
import uniffi.rise_core.UserProfile
import java.io.IOException

sealed interface ProfileUiState {
    data object Loading : ProfileUiState

    // `message` is feedback for the user ("Profile saved", or what was wrong)
    data class Ready(
        val profile: UserProfile?,
        val weights: List<BodyWeightEntry>,
        val message: String? = null
    ) : ProfileUiState

    data class Error(val message: String) : ProfileUiState
}

class ProfileViewModel(
    private val repository: RiseRepository,
    private val settings: SettingsRepository,
    private val restTimer: RestTimer,
    private val setTimer: SetTimer
) : ViewModel() {

    // The theme is not in Rust, so it does not go through the loading/saving states above
    val themeMode: StateFlow<ThemeMode> = settings.themeMode

    fun setThemeMode(mode: ThemeMode) = settings.setThemeMode(mode)

    val accent: StateFlow<Accent> = settings.accent

    fun setAccent(accent: Accent) = settings.setAccent(accent)

    val weightStep: StateFlow<Double> = settings.weightStep

    fun setWeightStep(step: Double) = settings.setWeightStep(step)

    val weightUnit: StateFlow<WeightUnit> = settings.weightUnit

    fun setWeightUnit(unit: WeightUnit) = settings.setWeightUnit(unit)

    val language: StateFlow<AppLanguage> = settings.language

    fun setLanguage(language: AppLanguage) = settings.setLanguage(language)

    val defaultRestSeconds: StateFlow<Int> = settings.defaultRestSeconds

    fun setDefaultRestSeconds(seconds: Int) = settings.setDefaultRestSeconds(seconds)

    val timedExtraSeconds: StateFlow<Int> = settings.timedExtraSeconds

    fun setTimedExtraSeconds(seconds: Int) = settings.setTimedExtraSeconds(seconds)

    val weeklyGoalDays: StateFlow<Int> = settings.weeklyGoalDays

    fun setWeeklyGoalDays(days: Int) = settings.setWeeklyGoalDays(days)

    private val _state = MutableStateFlow<ProfileUiState>(ProfileUiState.Loading)
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { refresh() }
    }

    // The screen sends the raw texts; turning them into numbers is not the screen's job
    fun saveProfile(sex: Sex?, birthYearText: String, heightText: String, mode: DumbbellWeightMode) {
        // An empty field is allowed (the value is optional); a non-number is not
        val birthYear = parseOptionalNumber(birthYearText)
        val height = parseOptionalNumber(heightText)
        if (birthYear.isFailure || height.isFailure) {
            viewModelScope.launch { refresh(appString(R.string.profile_numbers)) }
            return
        }

        write(appString(R.string.profile_saved)) {
            repository.saveProfile(sex, birthYear.getOrNull(), height.getOrNull(), mode)
        }
    }

    fun addBodyWeight(weightText: String) {
        // Accepts both 72.5 and 72,5, in the unit chosen in the Profile
        val value = weightText.trim().replace(',', '.').toDoubleOrNull()
        // Rust stores whole grams, so 72.5 kg becomes 72500. Up to 500 kg (about 1100 lb).
        val grams = value?.let { unitToGrams(it) }
        if (grams == null || grams <= 0 || grams > 500_000) {
            viewModelScope.launch {
                refresh(appString(R.string.weight_example, Units.weight.code))
            }
            return
        }

        write(appString(R.string.weight_saved)) { repository.addBodyWeight(grams.toUInt()) }
    }

    // Erases the workouts, routines, profile and weights. Theme and language stay.
    fun resetAllData() {
        write(appString(R.string.reset_done)) {
            repository.resetAllData()
            // A rest or a timed set that was running belongs to a workout that no longer exists
            restTimer.cancel()
            setTimer.cancel()
        }
    }

    fun exportBackup(uri: Uri) = backupWrite(appString(R.string.backup_saved)) {
        repository.exportBackupTo(uri)
    }

    fun importBackup(uri: Uri) = backupWrite(appString(R.string.backup_restored)) {
        repository.importBackupFrom(uri)
        // The running rest or timed set (if any) belonged to the old data
        restTimer.cancel()
        setTimer.cancel()
    }

    // Like write(), but a bad file is explained, and a file that cannot be read is an IOException
    private fun backupWrite(successMessage: String, action: suspend () -> Unit) {
        viewModelScope.launch {
            val message = try {
                action()
                successMessage
            } catch (e: StoreException) {
                appString(R.string.backup_invalid, storeMessage(e, R.string.save_failed))
            } catch (e: IOException) {
                appString(R.string.backup_file_error)
            }
            refresh(message)
        }
    }

    // Runs a write, then reads everything again with a message for the user
    private fun write(successMessage: String, action: suspend () -> Unit) {
        viewModelScope.launch {
            val message = try {
                action()
                successMessage
            } catch (e: StoreException) {
                // Rust validation errors carry a readable message
                storeMessage(e, R.string.save_failed)
            }
            refresh(message)
        }
    }

    private suspend fun refresh(message: String? = null) {
        _state.value = try {
            ProfileUiState.Ready(
                profile = repository.loadProfile(),
                weights = repository.listBodyWeights(),
                message = message
            )
        } catch (e: StoreException) {
            ProfileUiState.Error(storeMessage(e, R.string.load_profile_failed))
        }
    }

    // "" -> Result with null; "1995" -> Result with 1995; "abc" -> failure
    private fun parseOptionalNumber(text: String): Result<UShort?> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.success(null)
        val number = trimmed.toUShortOrNull()
            ?: return Result.failure(NumberFormatException(trimmed))
        return Result.success(number)
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = riseApplication()
                ProfileViewModel(app.repository, app.settings, app.restTimer, app.setTimer)
            }
        }
    }
}
