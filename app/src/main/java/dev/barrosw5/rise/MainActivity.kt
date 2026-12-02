package dev.barrosw5.rise

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import uniffi.rise_core.RiseStore
import uniffi.rise_core.StoreException
import uniffi.rise_core.greeting
import android.content.Context

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        var store: RiseStore? = null
        val dbStatus = try {
            val opened = openStore(this)
            store = opened
            "DB ready (${opened.exerciseCount()} exercises)"
        } catch (e: StoreException) {
            "DB error: ${e.message}"
        }

        setContent {
            RiseTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Column(modifier = Modifier.padding(innerPadding)) {
                        Text(dbStatus)
                        GreetingScreen()
                        SetTestScreen()
                        ExerciseScreen(store = store)
                    }
                }
            }
        }
    }
}

fun openStore(context: Context): RiseStore {
    val dbFile = context.getDatabasePath("rise.db")
    dbFile.parentFile?.mkdirs()
    return RiseStore.open(dbFile.absolutePath)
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
fun ExerciseScreen(store: RiseStore?, modifier: Modifier = Modifier) {
    // Exercise name the user typed
    var query by remember { mutableStateOf("") }
    // Values chosen in each dropdown (empty means "do not filter")
    var muscles by remember { mutableStateOf(emptyList<Muscle>()) }
    var equipment by remember { mutableStateOf(emptyList<Equipment>()) }
    var forces by remember { mutableStateOf(emptyList<Force>()) }
    var levels by remember { mutableStateOf(emptyList<Level>()) }
    var mechanics by remember { mutableStateOf(emptyList<Mechanic>()) }
    var categories by remember { mutableStateOf(emptyList<Category>()) }

    // Recomputed when the query or any filter changes, querying SQLite directly
    val exercises = remember(store, query, muscles, equipment, forces, levels, mechanics, categories) {
        if (store == null) {
            null
        } else {
            try {
                store.searchExercises(
                    query = query,
                    muscles = muscles,
                    equipment = equipment,
                    forces = forces,
                    levels = levels,
                    mechanics = mechanics,
                    categories = categories
                )
            } catch (_: StoreException) {
                null
            }
        }
    }

    Column(modifier = modifier) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search by exercise name...") },
            singleLine = true
        )
        // Buttons move to the next line when they do not fit
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EnumFilter("Muscles", Muscle.entries, muscles) { muscles = it }
            EnumFilter("Equipment", Equipment.entries, equipment) { equipment = it }
            EnumFilter("Force", Force.entries, forces) { forces = it }
            EnumFilter("Level", Level.entries, levels) { levels = it }
            EnumFilter("Mechanic", Mechanic.entries, mechanics) { mechanics = it }
            EnumFilter("Category", Category.entries, categories) { categories = it }
        }
        if (exercises == null) {
            Text("Could not load the exercises.")
        } else {
            NumberOfExercises(count = exercises.size)
            ExercisesList(exercises = exercises)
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
fun SetTestScreen(modifier: Modifier = Modifier, viewModel: WorkoutViewModel = viewModel()) {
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
