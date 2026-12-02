package dev.barrosw5.rise

import android.net.Uri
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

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
    const val PICK_EXERCISE = "pick_exercise"
    // "{id}" is replaced by the exercise id when navigating
    const val EXERCISE_DETAIL = "exercise/{id}"

    fun exerciseDetail(id: String) = "exercise/${Uri.encode(id)}"

    // The editor of one routine, and the catalogue opened to add an exercise to it
    const val TEMPLATE_EDITOR = "template/{id}"
    const val TEMPLATE_PICK = "template/{id}/pick"

    fun templateEditor(id: Long) = "template/$id"
    fun templatePick(id: Long) = "template/$id/pick"
}

// One button of the bottom bar
private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, R.string.tab_home, Icons.Filled.Home),
    Tab(Routes.WORKOUTS, R.string.tab_workouts, Icons.AutoMirrored.Filled.List),
    Tab(Routes.STATS, R.string.tab_stats, Icons.Filled.Info),
    Tab(Routes.PROFILE, R.string.tab_profile, Icons.Filled.Person)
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
                            icon = { Icon(tab.icon, contentDescription = appString(tab.label)) },
                            label = { Text(appString(tab.label)) }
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
                WorkoutsScreen(
                    onOpenTemplate = { navController.navigate(Routes.templateEditor(it)) },
                    onOpenCatalogue = { navController.navigate(Routes.EXERCISES) },
                    onWorkoutStarted = { navController.navigate(Routes.WORKOUT) }
                )
            }
            composable(Routes.STATS) { StatsScreen() }
            composable(Routes.PROFILE) { ProfileScreen() }

            composable(Routes.EXERCISES) {
                Column {
                    BackButton(onBack = { navController.popBackStack() })
                    ExerciseScreen(
                        onOpen = { navController.navigate(Routes.exerciseDetail(it.id)) }
                    )
                }
            }
            composable(
                route = Routes.EXERCISE_DETAIL,
                arguments = listOf(navArgument("id") { type = NavType.StringType })
            ) {
                Column {
                    BackButton(onBack = { navController.popBackStack() })
                    ExerciseDetailScreen()
                }
            }
            composable(Routes.WORKOUT) {
                Column {
                    BackButton(onBack = { navController.popBackStack() })
                    WorkoutScreen(
                        onAddExercise = { navController.navigate(Routes.PICK_EXERCISE) },
                        onOpenExercise = { navController.navigate(Routes.exerciseDetail(it)) },
                        // Finishing returns to Home
                        onFinished = { navController.popBackStack() },
                        viewModel = viewModel(factory = WorkoutViewModel.Factory)
                    )
                }
            }
            composable(
                route = Routes.TEMPLATE_EDITOR,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) { entry ->
                val templateId = entry.arguments?.getLong("id") ?: 0L
                Column {
                    BackButton(onBack = { navController.popBackStack() })
                    TemplateEditorScreen(
                        onAddExercise = { navController.navigate(Routes.templatePick(templateId)) },
                        onDeleted = { navController.popBackStack() }
                    )
                }
            }
            composable(
                route = Routes.TEMPLATE_PICK,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) {
                // Same idea as the workout picker: borrow the editor's ViewModel
                val editorEntry = remember(it) {
                    navController.getBackStackEntry(Routes.TEMPLATE_EDITOR)
                }
                val editorViewModel: TemplateEditorViewModel = viewModel(
                    viewModelStoreOwner = editorEntry,
                    factory = TemplateEditorViewModel.Factory
                )
                Column {
                    BackButton(onBack = { navController.popBackStack() })
                    Text(
                        appString(R.string.tap_to_add),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    ExerciseScreen(
                        onPick = { exercise ->
                            editorViewModel.addExercise(exercise.id)
                            navController.popBackStack()
                        }
                    )
                }
            }
            composable(Routes.PICK_EXERCISE) {
                // The workout screen is still on the back stack, so we borrow ITS ViewModel.
                // That way the pick is saved by the same object that shows the workout.
                val workoutEntry = remember(it) { navController.getBackStackEntry(Routes.WORKOUT) }
                val workoutViewModel: WorkoutViewModel = viewModel(
                    viewModelStoreOwner = workoutEntry,
                    factory = WorkoutViewModel.Factory
                )
                Column {
                    BackButton(onBack = { navController.popBackStack() })
                    Text(
                        appString(R.string.tap_to_add),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    ExerciseScreen(
                        onPick = { exercise ->
                            workoutViewModel.addExercise(exercise.id)
                            navController.popBackStack()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun StatsScreen(modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(16.dp)) {
        Text(appString(R.string.stats_title), style = MaterialTheme.typography.headlineMedium)
        Text(appString(R.string.stats_placeholder))
    }
}

@Composable
fun BackButton(onBack: () -> Unit) {
    TextButton(onClick = onBack) { Text(appString(R.string.back)) }
}
