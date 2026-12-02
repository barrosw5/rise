package dev.barrosw5.rise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController

// The name of each screen. A route is just a text id that the NavHost matches.
object Routes {
    // Top-level screens, reachable from the bottom bar
    const val HOME = "home"
    const val WORKOUTS = "workouts"
    const val STATS = "stats"
    const val PROFILE = "profile"

    // Full-screen pages opened from the tabs (no bottom bar)
    const val EXERCISES = "exercises"
    const val WORKOUT = "workout"
}

// One button of the bottom bar
private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Home", Icons.Filled.Home),
    Tab(Routes.WORKOUTS, "Workouts", Icons.AutoMirrored.Filled.List),
    Tab(Routes.STATS, "Stats", Icons.Filled.Info),
    Tab(Routes.PROFILE, "Profile", Icons.Filled.Person)
)

// The root of the app: bottom bar + the screen of the current route
@Composable
fun RiseApp() {
    // Remembers the stack of screens the user has visited (for the back button)
    val navController = rememberNavController()

    // Observing the back stack makes the bar redraw when the screen changes
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        bottomBar = {
            // Hidden on full-screen pages such as the active workout
            if (tabs.any { it.route == currentRoute }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    // Tabs do not pile up: going back from any tab returns to Home
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    // Tapping the current tab again does not open a copy
                                    launchSingleTop = true
                                    // Coming back to a tab restores what it showed before
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Routes.HOME) {
                // Screens receive plain lambdas, not the navController
                HomeScreen(onOpenWorkout = { navController.navigate(Routes.WORKOUT) })
            }
            composable(Routes.WORKOUTS) {
                WorkoutsScreen(onOpenExercises = { navController.navigate(Routes.EXERCISES) })
            }
            composable(Routes.STATS) { StatsScreen() }
            composable(Routes.PROFILE) { ProfileScreen() }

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
}

// Dashboard: quick data and shortcuts
@Composable
fun HomeScreen(onOpenWorkout: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Rise", style = MaterialTheme.typography.headlineMedium)
        // Temporary test panel from phase 3, replaced by the real dashboard later
        SetTestScreen()
        Button(onClick = onOpenWorkout) { Text("Workout") }
    }
}

// Templates (routines): view, create and edit them. For now it only opens the catalogue.
@Composable
fun WorkoutsScreen(onOpenExercises: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Workouts", style = MaterialTheme.typography.headlineMedium)
        Text("Your routines will live here.")
        Button(onClick = onOpenExercises) { Text("Exercise catalogue") }
    }
}

@Composable
fun StatsScreen(modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(16.dp)) {
        Text("Stats", style = MaterialTheme.typography.headlineMedium)
        Text("Body weight and strength progress will show here.")
    }
}

@Composable
fun ProfileScreen(modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(16.dp)) {
        Text("Profile", style = MaterialTheme.typography.headlineMedium)
        Text("Personal data and app theme will be here.")
    }
}

@Composable
fun BackButton(onBack: () -> Unit) {
    TextButton(onClick = onBack) { Text("< Back") }
}
