package dev.barrosw5.rise

import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import uniffi.rise_core.BodyWeightEntry
import uniffi.rise_core.DumbbellWeightMode
import uniffi.rise_core.Sex
import uniffi.rise_core.UserProfile
import java.text.DateFormat
import java.util.Date

// The screen only observes the state and forwards what the user does
@Composable
fun ProfileScreen(
    modifier: Modifier = Modifier,
    viewModel: ProfileViewModel = viewModel(factory = ProfileViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val weightStep by viewModel.weightStepKg.collectAsState()
    val language by viewModel.language.collectAsState()
    val restSeconds by viewModel.defaultRestSeconds.collectAsState()

    when (val current = state) {
        ProfileUiState.Loading -> Text(appString(R.string.loading), modifier = modifier.padding(16.dp))
        is ProfileUiState.Error -> Text(appString(R.string.error_prefix, current.message), modifier = modifier.padding(16.dp))
        is ProfileUiState.Ready -> ProfileContent(
            profile = current.profile,
            weights = current.weights,
            message = current.message,
            onSaveProfile = viewModel::saveProfile,
            onAddWeight = viewModel::addBodyWeight,
            themeMode = themeMode,
            onThemeChange = viewModel::setThemeMode,
            weightStep = weightStep,
            language = language,
            onLanguageChange = viewModel::setLanguage,
            onWeightStepChange = viewModel::setWeightStepKg,
            restSeconds = restSeconds,
            onRestSecondsChange = viewModel::setDefaultRestSeconds,
            modifier = modifier
        )
    }
}

@Composable
private fun ProfileContent(
    profile: UserProfile?,
    weights: List<BodyWeightEntry>,
    message: String?,
    onSaveProfile: (Sex?, String, String, DumbbellWeightMode) -> Unit,
    onAddWeight: (String) -> Unit,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    weightStep: Double,
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    onWeightStepChange: (Double) -> Unit,
    restSeconds: Int,
    onRestSecondsChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // Form fields live here while the user types. `remember(profile)` resets them
    // to the saved values whenever a new profile arrives from Rust.
    var sex by remember(profile) { mutableStateOf(profile?.sex) }
    var birthYear by remember(profile) { mutableStateOf(profile?.birthYear?.toString() ?: "") }
    var height by remember(profile) { mutableStateOf(profile?.heightCm?.toString() ?: "") }
    var mode by remember(profile) {
        mutableStateOf(profile?.dumbbellWeightMode ?: DumbbellWeightMode.PER_DUMBBELL)
    }
    var weightText by remember { mutableStateOf("") }

    // The page can be taller than the screen, so it scrolls
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(appString(R.string.profile_title), style = MaterialTheme.typography.headlineMedium)

        // The theme applies immediately, with no Save button
        Text(appString(R.string.theme), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = themeMode == ThemeMode.SYSTEM,
                onClick = { onThemeChange(ThemeMode.SYSTEM) },
                label = { Text(appString(R.string.theme_system)) }
            )
            FilterChip(
                selected = themeMode == ThemeMode.LIGHT,
                onClick = { onThemeChange(ThemeMode.LIGHT) },
                label = { Text(appString(R.string.theme_light)) }
            )
            FilterChip(
                selected = themeMode == ThemeMode.DARK,
                onClick = { onThemeChange(ThemeMode.DARK) },
                label = { Text(appString(R.string.theme_dark)) }
            )
        }

        // Used by the + and - buttons when you log a set
        Text(appString(R.string.language), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppLanguage.entries.forEach { option ->
                FilterChip(
                    selected = language == option,
                    // The screen is recreated in the new language right after the tap
                    onClick = { onLanguageChange(option) },
                    label = { Text(option.pretty()) }
                )
            }
        }

        Text(appString(R.string.weight_step_title), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1.0, 1.25, 2.5, 5.0).forEach { step ->
                FilterChip(
                    selected = weightStep == step,
                    onClick = { onWeightStepChange(step) },
                    label = { Text(formatNumber(step)) }
                )
            }
        }

        Text(appString(R.string.rest_title), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(60, 90, 120, 180).forEach { seconds ->
                FilterChip(
                    selected = restSeconds == seconds,
                    onClick = { onRestSecondsChange(seconds) },
                    label = { Text("$seconds s") }
                )
            }
        }
        // From Android 12 the rest alarm is only exact if the user allows it
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        ) {
            Text(appString(R.string.exact_alarms_hint))
            OutlinedButton(onClick = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            }) { Text(appString(R.string.allow_exact_alarms)) }
        }

        if (message != null) {
            Text(message, color = MaterialTheme.colorScheme.primary)
        }

        Text(appString(R.string.sex_optional), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = sex == Sex.MALE,
                // Tapping the selected chip again clears the choice
                onClick = { sex = if (sex == Sex.MALE) null else Sex.MALE },
                label = { Text(appString(R.string.male)) }
            )
            FilterChip(
                selected = sex == Sex.FEMALE,
                onClick = { sex = if (sex == Sex.FEMALE) null else Sex.FEMALE },
                label = { Text(appString(R.string.female)) }
            )
        }

        OutlinedTextField(
            value = birthYear,
            onValueChange = { birthYear = it },
            label = { Text(appString(R.string.birth_year)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true
        )
        OutlinedTextField(
            value = height,
            onValueChange = { height = it },
            label = { Text(appString(R.string.height_cm)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true
        )

        Text(appString(R.string.dumbbell_logged), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == DumbbellWeightMode.PER_DUMBBELL,
                onClick = { mode = DumbbellWeightMode.PER_DUMBBELL },
                label = { Text(appString(R.string.per_dumbbell)) }
            )
            FilterChip(
                selected = mode == DumbbellWeightMode.TOTAL,
                onClick = { mode = DumbbellWeightMode.TOTAL },
                label = { Text(appString(R.string.total_both)) }
            )
        }

        Button(onClick = { onSaveProfile(sex, birthYear, height, mode) }) {
            Text(appString(R.string.save_profile))
        }

        Text(appString(R.string.body_weight), style = MaterialTheme.typography.titleLarge)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = weightText,
                onValueChange = { weightText = it },
                label = { Text(appString(R.string.weight_in_kg)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                onAddWeight(weightText)
                weightText = ""
            }) { Text(appString(R.string.add)) }
        }

        if (weights.isEmpty()) {
            Text(appString(R.string.no_weighins))
        } else {
            // Newest first, as Rust returns them
            weights.take(10).forEach { entry ->
                Text("${formatKg(entry.weightGrams)} kg  -  ${formatDate(entry.measuredAt)}")
            }
        }
    }
}

// 72500 grams -> "72.5"
private fun formatKg(grams: UInt): String = "%.1f".format(grams.toDouble() / 1000)

// Epoch seconds (UTC) -> a date in the phone's language and time zone
private fun formatDate(epochSeconds: Long): String =
    DateFormat.getDateInstance().format(Date(epochSeconds * 1000))
