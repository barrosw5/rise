package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.rise_core.StoreException
import java.io.IOException

// ---------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------

sealed interface RoutineImportUiState {
    data object Loading : RoutineImportUiState
    // The file was read and checked: the user can see what it brings before importing
    data class Ready(val pkg: RoutinePackage) : RoutineImportUiState
    data object Importing : RoutineImportUiState
    data class Error(val message: String) : RoutineImportUiState
}

// Opens the file that arrived (tapped in another app, or picked with "Import routine"),
// shows what is in it, and imports it when the user says so
class RoutineImportViewModel(private val share: RoutineShare) : ViewModel() {

    private val _state = MutableStateFlow<RoutineImportUiState>(RoutineImportUiState.Loading)
    val state: StateFlow<RoutineImportUiState> = _state.asStateFlow()

    init {
        // The screen is opened right after the file is chosen, so the file is read now
        val uri = RiseApplication.instance.pendingRoutineUri
        RiseApplication.instance.pendingRoutineUri = null
        viewModelScope.launch {
            _state.value = if (uri == null) {
                RoutineImportUiState.Error(appString(R.string.err_invalid_routine_file))
            } else {
                try {
                    RoutineImportUiState.Ready(share.open(uri))
                } catch (e: Exception) {
                    RoutineImportUiState.Error(messageFor(e))
                }
            }
        }
    }

    // `onImported` gets the id of the new routine, so the screen can open it
    fun import(onImported: (Long) -> Unit) {
        val pkg = (_state.value as? RoutineImportUiState.Ready)?.pkg ?: return
        _state.value = RoutineImportUiState.Importing
        viewModelScope.launch {
            try {
                onImported(share.import(pkg))
            } catch (e: Exception) {
                _state.value = RoutineImportUiState.Error(messageFor(e))
            }
        }
    }

    // Only the errors that can happen with a file from outside are told apart; any other
    // failure of the same kind gets the same plain message
    private fun messageFor(e: Exception): String = when (e) {
        is StoreException -> storeMessage(e, R.string.err_invalid_routine_file)
        is BadRoutineFile, is IOException, is SecurityException ->
            appString(R.string.err_invalid_routine_file)
        else -> throw e
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { RoutineImportViewModel(riseApplication().routineShare) }
        }
    }
}

// ---------------------------------------------------------------------------
// UI
// ---------------------------------------------------------------------------

@Composable
fun ImportRoutineScreen(
    onBack: () -> Unit,
    onImported: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RoutineImportViewModel = viewModel(factory = RoutineImportViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    // True when the page opened before the file was read: then the preview fades in
    val openedLoading = remember { state is RoutineImportUiState.Loading }

    Column(modifier = modifier.fillMaxSize()) {
        TopBar(onBack = onBack, title = appString(R.string.import_title))

        when (val current = state) {
            // Reading the file is a blink: nothing to show, and the preview fades in
            RoutineImportUiState.Loading -> Unit
            // Writing the routine can take a moment, and it is an action the user asked for,
            // so it gets a placeholder shaped like the preview card
            RoutineImportUiState.Importing ->
                LoadingSkeleton(Modifier.padding(ScreenPadding), rows = 1, rowHeight = 80.dp)

            is RoutineImportUiState.Error ->
                EmptyNote(current.message, Modifier.padding(ScreenPadding))

            is RoutineImportUiState.Ready -> {
                val preview = current.pkg.preview
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fadeInIf(openedLoading)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = ScreenPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Panel {
                        Text(preview.name, style = MaterialTheme.typography.headlineSmall)
                        Text(
                            exerciseCountText(preview.exerciseCount.toInt()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // The custom exercises are created in this app, so they are named
                    if (preview.customExercises.isNotEmpty()) {
                        SectionHeader(appString(R.string.import_customs_title))
                        Panel {
                            preview.customExercises.forEach { name ->
                                Text(name, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    if (preview.skipped > 0u) {
                        Text(
                            appString(R.string.import_skipped, preview.skipped.toInt()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    EmptyNote(appString(R.string.import_note))
                }
                AccentButton(
                    appString(R.string.import_button),
                    onClick = { viewModel.import(onImported) },
                    enabled = preview.exerciseCount > 0u,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScreenPadding, vertical = 12.dp)
                )
            }
        }
    }
}
