package dev.barrosw5.rise

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.barrosw5.rise.ui.theme.RiseTheme
import uniffi.rise_core.Category
import uniffi.rise_core.Equipment
import uniffi.rise_core.Exercise
import uniffi.rise_core.Force
import uniffi.rise_core.Level
import uniffi.rise_core.Mechanic
import uniffi.rise_core.Muscle
import uniffi.rise_core.greeting

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val settings = (application as RiseApplication).settings

        setContent {
            val themeMode by settings.themeMode.collectAsState()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // Keeps the status and navigation bar icons readable on the chosen theme
            SideEffect {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            RiseTheme(darkTheme = darkTheme) {
                RiseApp()
            }
        }
    }
}

@Composable
fun GreetingScreen(modifier: Modifier = Modifier) {
    // Compose redraws the screen when this value changes
    var message by remember { mutableStateOf("") }

    Column(modifier = modifier) {
        Button(onClick = { message = greeting("Barros") }) {
            Text("Say hi")
        }
        Text(message)
    }
}

@Composable
fun ExerciseScreen(
    modifier: Modifier = Modifier,
    viewModel: ExercisesViewModel = viewModel(factory = ExercisesViewModel.Factory)
) {
    val filters by viewModel.filters.collectAsState()
    val state by viewModel.state.collectAsState()

    Column(modifier = modifier) {
        OutlinedTextField(
            value = filters.query,
            // copy() builds a new filters object with only this field changed
            onValueChange = { viewModel.setFilters(filters.copy(query = it)) },
            label = { Text("Search by exercise name...") },
            singleLine = true
        )
        // Buttons move to the next line when they do not fit
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EnumFilter("Muscles", Muscle.entries, filters.muscles) {
                viewModel.setFilters(filters.copy(muscles = it))
            }
            EnumFilter("Equipment", Equipment.entries, filters.equipment) {
                viewModel.setFilters(filters.copy(equipment = it))
            }
            EnumFilter("Force", Force.entries, filters.forces) {
                viewModel.setFilters(filters.copy(forces = it))
            }
            EnumFilter("Level", Level.entries, filters.levels) {
                viewModel.setFilters(filters.copy(levels = it))
            }
            EnumFilter("Mechanic", Mechanic.entries, filters.mechanics) {
                viewModel.setFilters(filters.copy(mechanics = it))
            }
            EnumFilter("Category", Category.entries, filters.categories) {
                viewModel.setFilters(filters.copy(categories = it))
            }
        }
        when (val current = state) {
            ExercisesUiState.Loading -> Text("Loading...")
            is ExercisesUiState.Error -> Text("Error: ${current.message}")
            is ExercisesUiState.Ready -> {
                NumberOfExercises(count = current.exercises.size)
                ExercisesList(exercises = current.exercises)
            }
        }
    }
}

@Composable
fun NumberOfExercises(count: Int?, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text("Number of Exercises: $count")
    }
}

@Composable
fun ExercisesList(exercises: List<Exercise>, modifier: Modifier = Modifier) {
    LazyColumn(modifier = modifier) {
        // Called only for the rows that need to be on screen
        items(exercises) { exercise ->
            Text("Name: ${exercise.name} \nLevel: ${exercise.level} \nEquipment: ${exercise.equipment ?: "NONE"} \nPrimary Muscle Group: ${exercise.primaryMuscles}\n")
        }
    }
}

// Multi-choice dropdown that works with any enum (T)
@Composable
fun <T : Enum<T>> EnumFilter(
    label: String,
    options: List<T>,
    selected: List<T>,
    onChange: (List<T>) -> Unit
) {
    // Only this composable cares whether the menu is open
    var expanded by remember { mutableStateOf(false) }

    Box {
        Button(onClick = { expanded = true }) {
            Text("$label (${selected.size})")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                val checked = option in selected

                DropdownMenuItem(
                    text = { Text(option.name) },
                    leadingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
                    // Builds a new list, so Compose notices the change
                    onClick = { onChange(if (checked) selected - option else selected + option) }
                )
            }
        }
    }
}

// TEMPORARY test screen: it only draws the state and forwards button clicks
@Composable
fun SetTestScreen(modifier: Modifier = Modifier, viewModel: WorkoutViewModel = viewModel(factory = WorkoutViewModel.Factory)) {
    // Compose redraws this screen every time the ViewModel publishes a new state
    val state by viewModel.state.collectAsState()

    Column(modifier = modifier) {
        when (val current = state) {
            WorkoutUiState.Loading -> Text("Loading...")
            is WorkoutUiState.Error -> Text("Error: ${current.message}")
            is WorkoutUiState.Ready -> {
                val active = current.active
                Text(
                    if (active == null) "No active workout"
                    else "Active workout #${active.workoutId}: ${active.setCount} sets saved"
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { viewModel.logTestSet() }) { Text("Log test set") }
            Button(onClick = { viewModel.finishWorkout() }) { Text("Finish workout") }
        }
    }
}
