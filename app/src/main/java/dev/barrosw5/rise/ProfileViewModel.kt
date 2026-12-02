package dev.barrosw5.rise

import androidx.lifecycle.ViewModel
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
import kotlin.math.roundToLong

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
    private val settings: SettingsRepository
) : ViewModel() {

    // The theme is not in Rust, so it does not go through the loading/saving states above
    val themeMode: StateFlow<ThemeMode> = settings.themeMode

    fun setThemeMode(mode: ThemeMode) = settings.setThemeMode(mode)

    val weightStepKg: StateFlow<Double> = settings.weightStepKg

    fun setWeightStepKg(step: Double) = settings.setWeightStepKg(step)

    val language: StateFlow<AppLanguage> = settings.language

    fun setLanguage(language: AppLanguage) = settings.setLanguage(language)

    val defaultRestSeconds: StateFlow<Int> = settings.defaultRestSeconds

    fun setDefaultRestSeconds(seconds: Int) = settings.setDefaultRestSeconds(seconds)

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

    fun addBodyWeight(kgText: String) {
        // Accepts both 72.5 and 72,5
        val kg = kgText.trim().replace(',', '.').toDoubleOrNull()
        if (kg == null || kg <= 0.0 || kg > 500.0) {
            viewModelScope.launch { refresh(appString(R.string.weight_example)) }
            return
        }

        // Rust stores whole grams, so 72.5 kg becomes 72500
        val grams = (kg * 1000).roundToLong().toUInt()
        write(appString(R.string.weight_saved)) { repository.addBodyWeight(grams) }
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
                ProfileViewModel(app.repository, app.settings)
            }
        }
    }
}
