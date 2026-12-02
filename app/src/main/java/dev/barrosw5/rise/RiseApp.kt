package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

// The name of each screen. A route is just a text id that the NavHost matches.
object Routes {
    const val HOME = "home"
    const val EXERCISES = "exercises"
    const val WORKOUT = "workout"
}

// The root of the app: decides which screen is visible
@Composable
fun RiseApp(modifier: Modifier = Modifier) {
    // Remembers the stack of screens the user has visited (for the back button)
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        modifier = modifier
    ) {
        composable(Routes.HOME) {
            // Screens receive plain lambdas, not the navController
            HomeScreen(
                onOpenExercises = { navController.navigate(Routes.EXERCISES) },
                onOpenWorkout = { navController.navigate(Routes.WORKOUT) }
            )
        }
        composable(Routes.EXERCISES) {
            Column {
                BackButton(onBack = { navController.popBackStack() })
                ExerciseScreen()
            }
        }
        composable(Routes.WORKOUT) {
            Column {
                BackButton(onBack = { navController.popBackStack() })
                Text("Workout screen (coming soon)")
            }
        }
    }
}

@Composable
fun HomeScreen(
    onOpenExercises: () -> Unit,
    onOpenWorkout: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Rise", style = MaterialTheme.typography.headlineMedium)
        // Temporary test panel from phase 3, replaced by the real home later
        SetTestScreen()
        Button(onClick = onOpenWorkout) { Text("Workout") }
        Button(onClick = onOpenExercises) { Text("Exercises") }
    }
}

@Composable
fun BackButton(onBack: () -> Unit) {
    TextButton(onClick = onBack) { Text("< Back") }
}
