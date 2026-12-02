package dev.barrosw5.rise

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.barrosw5.rise.ui.theme.RiseTheme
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
