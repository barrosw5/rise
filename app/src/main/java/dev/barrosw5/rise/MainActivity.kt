package dev.barrosw5.rise

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.barrosw5.rise.ui.theme.RiseTheme
import uniffi.rise_core.Exercise
import uniffi.rise_core.greeting
import uniffi.rise_core.searchExercises

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RiseTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Column(modifier = Modifier.padding(innerPadding)) {
                        GreetingScreen()
                        ExerciseScreen()
                    }

                }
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
fun ExerciseScreen(modifier: Modifier = Modifier) {
    // What the user typed
    var query by remember { mutableStateOf("") }
    // Recomputed only when query changes
    val exercises = remember(query) { searchExercises(query, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()) }

    Column(modifier = modifier) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search by exercise name...") },
            singleLine = true
        )
        NumberOfExercises(count = exercises.size)
        ExercisesList(exercises = exercises)
    }
}

@Composable
fun NumberOfExercises(count: Int, modifier: Modifier = Modifier) {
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