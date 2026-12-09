package dev.barrosw5.rise

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.barrosw5.rise.ui.theme.Accent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.material3.IconButton
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The screen only observes the state and forwards what the user does
@Composable
fun ProfileScreen(
    updateState: UpdateUiState,
    currentVersion: String,
    onCheckUpdate: () -> Unit,
    releaseNotes: ReleaseNotesState,
    onLoadReleaseNotes: () -> Unit,
    onDownloadUpdate: () -> Unit,
    // True when the user came from the notice on Home: scroll down to the update section
    scrollToUpdate: Boolean,
    onScrolledToUpdate: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProfileViewModel = viewModel(factory = ProfileViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val accent by viewModel.accent.collectAsState()
    val weightStep by viewModel.weightStep.collectAsState()
    val weightUnit by viewModel.weightUnit.collectAsState()
    val language by viewModel.language.collectAsState()
    val restSeconds by viewModel.defaultRestSeconds.collectAsState()
    val timedExtra by viewModel.timedExtraSeconds.collectAsState()
    val weeklyGoal by viewModel.weeklyGoalDays.collectAsState()

    // Which half of the Profile is open. It lives here (not in ProfileContent) so the loading
    // state can already show the real title and the two choices, with blocks only where the
    // data will be. The update pop-up asks for the Data half, where the update button is.
    var section by rememberSaveable { mutableStateOf(SECTION_PREFERENCES) }
    LaunchedEffect(scrollToUpdate) { if (scrollToUpdate) section = SECTION_DATA }

    when (val current = state) {
        ProfileUiState.Loading -> Column(
            modifier = modifier.padding(horizontal = ScreenPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ScreenTitle(appString(R.string.profile_title))
            ProfileSections(section) { section = it }
            // The title and the two choices are real; the blocks are the size of the first two
            // panels of the Preferences half (appearance, then training)
            Skeleton {
                SkeletonBlock(Modifier.fillMaxWidth(), height = 220.dp)
                SkeletonBlock(Modifier.fillMaxWidth(), height = 280.dp)
            }
        }
        is ProfileUiState.Error -> Text(appString(R.string.error_prefix, current.message), modifier = modifier.padding(16.dp))
        is ProfileUiState.Ready -> ProfileContent(
            profile = current.profile,
            weights = current.weights,
            message = current.message,
            onSaveProfile = viewModel::saveProfile,
            onAddWeight = viewModel::addBodyWeight,
            onReset = viewModel::resetAllData,
            onExportBackup = viewModel::exportBackup,
            onImportBackup = viewModel::importBackup,
            themeMode = themeMode,
            onThemeChange = viewModel::setThemeMode,
            accent = accent,
            onAccentChange = viewModel::setAccent,
            weightStep = weightStep,
            language = language,
            onLanguageChange = viewModel::setLanguage,
            onWeightStepChange = viewModel::setWeightStep,
            weightUnit = weightUnit,
            onWeightUnitChange = viewModel::setWeightUnit,
            restSeconds = restSeconds,
            onRestSecondsChange = viewModel::setDefaultRestSeconds,
            timedExtraSeconds = timedExtra,
            onTimedExtraChange = viewModel::setTimedExtraSeconds,
            weeklyGoal = weeklyGoal,
            onWeeklyGoalChange = viewModel::setWeeklyGoalDays,
            updateState = updateState,
            currentVersion = currentVersion,
            onCheckUpdate = onCheckUpdate,
            releaseNotes = releaseNotes,
            onLoadReleaseNotes = onLoadReleaseNotes,
            onDownloadUpdate = onDownloadUpdate,
            scrollToUpdate = scrollToUpdate,
            onScrolledToUpdate = onScrolledToUpdate,
            section = section,
            onSectionChange = { section = it },
            modifier = modifier
        )
    }
}

private const val SECTION_PREFERENCES = 0
private const val SECTION_DATA = 1

// The two halves of the Profile. "Preferences" is how the app looks and behaves; "Data" is
// what is about you and your data (profile, weight, backup, updates, reset).
@Composable
private fun ProfileSections(section: Int, onChange: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(
            appString(R.string.profile_tab_preferences),
            section == SECTION_PREFERENCES,
            { onChange(SECTION_PREFERENCES) }
        )
        Pill(appString(R.string.profile_tab_data), section == SECTION_DATA, { onChange(SECTION_DATA) })
    }
}

@Composable
private fun ProfileContent(
    profile: UserProfile?,
    weights: List<BodyWeightEntry>,
    message: String?,
    onSaveProfile: (Sex?, String, String, DumbbellWeightMode) -> Unit,
    onAddWeight: (String) -> Unit,
    onReset: () -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri) -> Unit,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    accent: Accent,
    onAccentChange: (Accent) -> Unit,
    weightStep: Double,
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    onWeightStepChange: (Double) -> Unit,
    weightUnit: WeightUnit,
    onWeightUnitChange: (WeightUnit) -> Unit,
    restSeconds: Int,
    onRestSecondsChange: (Int) -> Unit,
    timedExtraSeconds: Int,
    onTimedExtraChange: (Int) -> Unit,
    weeklyGoal: Int,
    onWeeklyGoalChange: (Int) -> Unit,
    updateState: UpdateUiState,
    currentVersion: String,
    onCheckUpdate: () -> Unit,
    releaseNotes: ReleaseNotesState,
    onLoadReleaseNotes: () -> Unit,
    onDownloadUpdate: () -> Unit,
    scrollToUpdate: Boolean,
    onScrolledToUpdate: () -> Unit,
    section: Int,
    onSectionChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val preferences = section == SECTION_PREFERENCES
    val scroll = rememberScrollState()
    // Changing half starts at the top (but a page that is opened again keeps where it was)
    var shownSection by remember { mutableStateOf(section) }
    LaunchedEffect(section) {
        if (section != shownSection) {
            shownSection = section
            scroll.scrollTo(0)
        }
    }
    val uriHandler = LocalUriHandler.current

    // Marks the update section, so we can ask the scroll area to bring it into view
    val updateRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(scrollToUpdate) {
        if (scrollToUpdate) {
            // Wait two frames: the first one switches to the Data half and builds it, the
            // second one measures and places the update section
            withFrameNanos { }
            withFrameNanos { }
            updateRequester.bringIntoView()
            onScrolledToUpdate()
        }
    }

    // Form fields live here while the user types. `remember(profile)` resets them
    // to the saved values whenever a new profile arrives from Rust.
    var sex by remember(profile) { mutableStateOf(profile?.sex) }
    var birthYear by remember(profile) { mutableStateOf(profile?.birthYear?.toString() ?: "") }
    var height by remember(profile) { mutableStateOf(profile?.heightCm?.toString() ?: "") }
    var mode by remember(profile) {
        mutableStateOf(profile?.dumbbellWeightMode ?: DumbbellWeightMode.PER_DUMBBELL)
    }
    var weightText by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    // The file chosen to import, waiting for the user to confirm the replacement
    var pendingImport by remember { mutableStateOf<Uri?>(null) }

    // The system file pickers: the app never sees the file system, only the Uri the user picks
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) onExportBackup(uri) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) pendingImport = uri }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(appString(R.string.backup_import_title)) },
            text = { Text(appString(R.string.backup_import_text)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    onImportBackup(uri)
                }) {
                    Text(appString(R.string.backup_import_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) { Text(appString(R.string.cancel)) }
            }
        )
    }

    if (confirmReset) {
        ResetDialog(
            onConfirm = {
                confirmReset = false
                onReset()
            },
            onDismiss = { confirmReset = false }
        )
    }

    // The page can be taller than the screen, so it scrolls
    Column(
        modifier = modifier
            .verticalScroll(scroll)
            .padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle(appString(R.string.profile_title))
        ProfileSections(section, onSectionChange)

        // Feedback of the last action ("Profile saved", "Backup restored"...)
        if (message != null) {
            Panel(highlighted = true, padding = 12.dp) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // ---- How the app looks. These apply at once, with no Save button.
        if (preferences) SectionHeader(appString(R.string.appearance))
        if (preferences) Panel {
            FieldLabel(appString(R.string.theme))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Pill(appString(R.string.theme_system), themeMode == ThemeMode.SYSTEM, { onThemeChange(ThemeMode.SYSTEM) })
                Pill(appString(R.string.theme_light), themeMode == ThemeMode.LIGHT, { onThemeChange(ThemeMode.LIGHT) })
                Pill(appString(R.string.theme_dark), themeMode == ThemeMode.DARK, { onThemeChange(ThemeMode.DARK) })
            }
            FieldLabel(appString(R.string.accent_title))
            AccentSwatches(selected = accent, onSelect = onAccentChange)
            FieldLabel(appString(R.string.app_icon_title))
            AppIconPicker()
            FieldLabel(appString(R.string.language))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppLanguage.entries.forEach { option ->
                    // The screen is recreated in the new language right after the tap
                    Pill(option.pretty(), language == option, { onLanguageChange(option) })
                }
            }
        }

        // ---- How a workout behaves
        if (preferences) SectionHeader(appString(R.string.training_settings))
        if (preferences) Panel {
            // Weights are saved in grams, so changing this only changes how they are shown
            FieldLabel(appString(R.string.weight_unit_title))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WeightUnit.entries.forEach { unit ->
                    Pill(unit.code, weightUnit == unit, { onWeightUnitChange(unit) })
                }
            }
            // Used by the + and - buttons when you log a set
            FieldLabel(appString(R.string.weight_step_title, weightUnit.code))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val steps = if (weightUnit == WeightUnit.KG) listOf(1.0, 1.25, 2.5, 5.0) else listOf(2.5, 5.0, 10.0)
                steps.forEach { step ->
                    Pill(formatNumber(step), weightStep == step, { onWeightStepChange(step) })
                }
            }
            FieldLabel(appString(R.string.rest_title))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(60, 90, 120, 180).forEach { seconds ->
                    Pill(formatDuration(seconds), restSeconds == seconds, { onRestSecondsChange(seconds) })
                }
            }
            // The "+N s" button of the countdown of a timed set
            FieldLabel(appString(R.string.timed_extra_title))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(15, 30, 45, 60).forEach { seconds ->
                    Pill(formatDuration(seconds), timedExtraSeconds == seconds, { onTimedExtraChange(seconds) })
                }
            }
            // Days per week: Home shows your progress and the streak of weeks that met it
            FieldLabel(appString(R.string.weekly_goal_title))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                (0..7).forEach { days ->
                    val label = if (days == 0) appString(R.string.goal_off) else days.toString()
                    Pill(label, weeklyGoal == days, { onWeeklyGoalChange(days) })
                }
            }
            // From Android 12 the rest alarm is only exact if the user allows it
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
            ) {
                Text(
                    appString(R.string.exact_alarms_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                GhostButton(
                    appString(R.string.allow_exact_alarms),
                    onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    },
                    icon = RiseIcons.Timer
                )
            }
        }

        // ---- About you (used later for strength levels)
        if (!preferences) SectionHeader(appString(R.string.about_you))
        if (!preferences) Panel {
            FieldLabel(appString(R.string.sex_optional))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Tapping the chosen one again clears the choice
                Pill(appString(R.string.male), sex == Sex.MALE, { sex = if (sex == Sex.MALE) null else Sex.MALE })
                Pill(appString(R.string.female), sex == Sex.FEMALE, { sex = if (sex == Sex.FEMALE) null else Sex.FEMALE })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = birthYear,
                    onValueChange = { birthYear = it },
                    label = { Text(appString(R.string.birth_year)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = height,
                    onValueChange = { height = it },
                    label = { Text(appString(R.string.height_cm)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            FieldLabel(appString(R.string.dumbbell_logged))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Pill(appString(R.string.per_dumbbell), mode == DumbbellWeightMode.PER_DUMBBELL, { mode = DumbbellWeightMode.PER_DUMBBELL })
                Pill(appString(R.string.total_both), mode == DumbbellWeightMode.TOTAL, { mode = DumbbellWeightMode.TOTAL })
            }
            AccentButton(
                appString(R.string.save_profile),
                onClick = { onSaveProfile(sex, birthYear, height, mode) },
                icon = RiseIcons.Check,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // ---- Body weight: add a weigh-in, see the latest ones
        if (!preferences) SectionHeader(appString(R.string.body_weight))
        if (!preferences) Panel {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = weightText,
                    onValueChange = { weightText = it },
                    label = { Text(appString(R.string.weight_in_unit, Units.weight.code)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                // Same height as the text field next to it (56 dp)
                GhostButton(
                    appString(R.string.add),
                    onClick = {
                        onAddWeight(weightText)
                        weightText = ""
                    },
                    icon = RiseIcons.Plus,
                    modifier = Modifier.height(56.dp)
                )
            }

            if (weights.isEmpty()) {
                EmptyNote(appString(R.string.no_weighins))
            } else {
                // Newest first, as Rust returns them
                weights.take(5).forEachIndexed { index, entry ->
                    if (index > 0) Hairline()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            formatWeight(entry.weightGrams),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (index == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            formatDate(entry.measuredAt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // ---- Your data: backup and reset
        if (!preferences) SectionHeader(appString(R.string.backup_title))
        if (!preferences) Panel {
            Text(
                appString(R.string.backup_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton(
                    appString(R.string.backup_export),
                    onClick = {
                        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                        exportLauncher.launch("rise-backup-$day.json")
                    },
                    modifier = Modifier.weight(1f)
                )
                GhostButton(
                    appString(R.string.backup_import),
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // ---- Updates: ask GitHub for the latest release. The version in use is shown below.
        if (!preferences) SectionHeader(appString(R.string.updates_title))
        if (!preferences) Panel(modifier = Modifier.bringIntoViewRequester(updateRequester)) {
            // The button takes the free width; the GitHub icon sits next to it
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (updateState) {
                    // A newer version exists: download it (also the "try again" after a failure)
                    is UpdateUiState.Available -> AccentButton(
                        appString(R.string.update_install, updateState.release.version),
                        onClick = onDownloadUpdate,
                        modifier = Modifier.weight(1f)
                    )
                    is UpdateUiState.DownloadFailed -> AccentButton(
                        appString(R.string.update_retry),
                        onClick = onDownloadUpdate,
                        modifier = Modifier.weight(1f)
                    )
                    is UpdateUiState.Downloading -> GhostButton(
                        appString(R.string.update_downloading, updateState.percent),
                        onClick = {},
                        enabled = false,
                        modifier = Modifier.weight(1f)
                    )
                    // Downloaded: hand the file to the Android installer
                    is UpdateUiState.ReadyToInstall -> AccentButton(
                        appString(R.string.update_ready, updateState.release.version),
                        onClick = { installApk(context, updateState.apk) },
                        modifier = Modifier.weight(1f)
                    )
                    else -> {
                        val checking = updateState == UpdateUiState.Checking
                        GhostButton(
                            appString(if (checking) R.string.update_checking else R.string.update_check),
                            onClick = onCheckUpdate,
                            enabled = !checking,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                // Opens the project page in the browser
                IconButton(onClick = { uriHandler.openUri(REPO_URL) }) {
                    Icon(
                        RiseIcons.GitHub,
                        contentDescription = appString(R.string.open_github),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            // The answer of the last check
            when (updateState) {
                UpdateUiState.UpToDate -> Text(
                    appString(R.string.update_up_to_date),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                UpdateUiState.Failed -> Text(
                    appString(R.string.update_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                is UpdateUiState.DownloadFailed -> Text(
                    appString(R.string.update_download_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                is UpdateUiState.ReadyToInstall -> Text(
                    appString(R.string.update_allow_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> Unit
            }
            // The version installed on this phone, right under the button
            Text(
                appString(R.string.update_current_version, currentVersion),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // The list of past releases: opens and closes, loaded from GitHub the first time
            var notesOpen by rememberSaveable { mutableStateOf(false) }
            TextAction(
                appString(if (notesOpen) R.string.release_notes_hide else R.string.release_notes_show),
                onClick = {
                    notesOpen = !notesOpen
                    if (notesOpen) onLoadReleaseNotes()
                }
            )
            if (notesOpen) {
                when (releaseNotes) {
                    is ReleaseNotesState.Loaded -> ReleaseNotesList(releaseNotes.notes)
                    ReleaseNotesState.Failed -> Text(
                        appString(R.string.release_notes_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.clickable { onLoadReleaseNotes() }
                    )
                    else -> Text(
                        appString(R.string.update_checking),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Dangerous action, at the very end and behind a confirmation
        if (!preferences) SectionHeader(appString(R.string.reset_title))
        if (!preferences) Panel(modifier = Modifier.padding(bottom = 16.dp)) {
            Text(
                appString(R.string.reset_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            GhostButton(
                appString(R.string.reset_button),
                onClick = { confirmReset = true },
                icon = RiseIcons.Trash,
                danger = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // The name is a link to the author's GitHub page
        MadeBy(modifier = Modifier.padding(bottom = 24.dp))
    }
}

// "Made by barrosw5", with the name as a link. The sentence comes from strings.xml (so it is
// translated), and we find where the name sits in it to give only the name the link.
@Composable
private fun MadeBy(modifier: Modifier = Modifier) {
    val sentence = appString(R.string.made_by, AUTHOR)
    val start = sentence.indexOf(AUTHOR)
    val linkColor = MaterialTheme.colorScheme.primary
    val text = buildAnnotatedString {
        append(sentence.substring(0, start))
        withLink(
            LinkAnnotation.Url(
                AUTHOR_URL,
                TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
            )
        ) { append(AUTHOR) }
        append(sentence.substring(start + AUTHOR.length))
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth()
    )
}

private const val AUTHOR = "barrosw5"
private const val AUTHOR_URL = "https://github.com/barrosw5"
private const val REPO_URL = "https://github.com/barrosw5/rise"

// The small grey name above a group of choices
@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun ResetDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.reset_title)) },
        text = { Text(appString(R.string.reset_text)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(appString(R.string.reset_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(appString(R.string.cancel)) } }
    )
}

// One circle per accent colour; the chosen one has a ring around it
@Composable
private fun AccentSwatches(selected: Accent, onSelect: (Accent) -> Unit) {
    // Show each accent in the tone it really has in the current mode
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Accent.entries.forEach { option ->
            val chosen = option == selected
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .border(
                        width = 2.dp,
                        color = if (chosen) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable { onSelect(option) }
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(if (dark) option.dark else option.light),
                contentAlignment = Alignment.Center
            ) {
                if (chosen) {
                    Icon(
                        RiseIcons.Check,
                        contentDescription = accentName(option),
                        tint = if (dark) option.onDark else option.onLight,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private fun accentName(accent: Accent): String = appString(
    when (accent) {
        Accent.GREEN -> R.string.accent_green
        Accent.RED -> R.string.accent_red
        Accent.BLUE -> R.string.accent_blue
        Accent.YELLOW -> R.string.accent_yellow
        Accent.MONO -> R.string.accent_mono
    }
)

// Epoch seconds (UTC) -> a date in the phone's language and time zone
private fun formatDate(epochSeconds: Long): String =
    DateFormat.getDateInstance().format(Date(epochSeconds * 1000))
