package dev.barrosw5.rise

import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
    val restSeconds by viewModel.defaultRestSeconds.collectAsState()

    when (val current = state) {
        ProfileUiState.Loading -> Text("Loading...", modifier = modifier.padding(16.dp))
        is ProfileUiState.Error -> Text("Error: ${current.message}", modifier = modifier.padding(16.dp))
        is ProfileUiState.Ready -> ProfileContent(
            profile = current.profile,
            weights = current.weights,
            message = current.message,
            onSaveProfile = viewModel::saveProfile,
            onAddWeight = viewModel::addBodyWeight,
            themeMode = themeMode,
            onThemeChange = viewModel::setThemeMode,
            weightStep = weightStep,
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
        Text("Profile", style = MaterialTheme.typography.headlineMedium)

        // The theme applies immediately, with no Save button
        Text("Theme", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = themeMode == ThemeMode.SYSTEM,
                onClick = { onThemeChange(ThemeMode.SYSTEM) },
                label = { Text("System") }
            )
            FilterChip(
                selected = themeMode == ThemeMode.LIGHT,
                onClick = { onThemeChange(ThemeMode.LIGHT) },
                label = { Text("Light") }
            )
            FilterChip(
                selected = themeMode == ThemeMode.DARK,
                onClick = { onThemeChange(ThemeMode.DARK) },
                label = { Text("Dark") }
            )
        }

        // Used by the + and - buttons when you log a set
        Text("Weight step in a workout (kg)", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1.0, 1.25, 2.5, 5.0).forEach { step ->
                FilterChip(
                    selected = weightStep == step,
                    onClick = { onWeightStepChange(step) },
                    label = { Text(step.toString()) }
                )
            }
        }

        Text("Rest between sets", style = MaterialTheme.typography.titleSmall)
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
            Text("The rest alert may be a little late. Allow exact alarms for it to be on time.")
            OutlinedButton(onClick = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            }) { Text("Allow exact alarms") }
        }

        if (message != null) {
            Text(message, color = MaterialTheme.colorScheme.primary)
        }

        Text("Sex (optional)", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = sex == Sex.MALE,
                // Tapping the selected chip again clears the choice
                onClick = { sex = if (sex == Sex.MALE) null else Sex.MALE },
                label = { Text("Male") }
            )
            FilterChip(
                selected = sex == Sex.FEMALE,
                onClick = { sex = if (sex == Sex.FEMALE) null else Sex.FEMALE },
                label = { Text("Female") }
            )
        }

        OutlinedTextField(
            value = birthYear,
            onValueChange = { birthYear = it },
            label = { Text("Birth year (optional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true
        )
        OutlinedTextField(
            value = height,
            onValueChange = { height = it },
            label = { Text("Height in cm (optional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true
        )

        Text("Dumbbell weight is logged as", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == DumbbellWeightMode.PER_DUMBBELL,
                onClick = { mode = DumbbellWeightMode.PER_DUMBBELL },
                label = { Text("Per dumbbell") }
            )
            FilterChip(
                selected = mode == DumbbellWeightMode.TOTAL,
                onClick = { mode = DumbbellWeightMode.TOTAL },
                label = { Text("Total of both") }
            )
        }

        Button(onClick = { onSaveProfile(sex, birthYear, height, mode) }) {
            Text("Save profile")
        }

        Text("Body weight", style = MaterialTheme.typography.titleLarge)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = weightText,
                onValueChange = { weightText = it },
                label = { Text("Weight in kg") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                onAddWeight(weightText)
                weightText = ""
            }) { Text("Add") }
        }

        if (weights.isEmpty()) {
            Text("No weigh-ins yet.")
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
