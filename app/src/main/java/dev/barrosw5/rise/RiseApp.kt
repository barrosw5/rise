package dev.barrosw5.rise

import android.net.Uri
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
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
    // The picker that swaps the exercise of one entry of the running workout ("{id}" = entry id)
    const val REPLACE_EXERCISE = "replace_exercise/{id}"

    fun replaceExercise(workoutExerciseId: Long) = "replace_exercise/$workoutExerciseId"
    // "{id}" is replaced by the exercise id when navigating
    const val EXERCISE_DETAIL = "exercise/{id}"

    fun exerciseDetail(id: String) = "exercise/${Uri.encode(id)}"

    // The page shown after finishing a workout ("{id}" = the finished workout)
    const val WORKOUT_SUMMARY = "summary/{id}"

    fun workoutSummary(id: Long) = "summary/$id"

    // The list of past workouts, and one of them with what was done
    const val HISTORY = "history"
    const val HISTORY_DETAIL = "history/{id}"

    fun historyDetail(id: Long) = "history/$id"

    // The overview of one routine (what is in it, and Start), its editor, and the
    // catalogue opened to add an exercise to it
    const val TEMPLATE_VIEW = "template/{id}/view"
    const val TEMPLATE_EDITOR = "template/{id}"
    const val TEMPLATE_PICK = "template/{id}/pick"

    // A routine file that arrived (see RoutineImport.kt); the file itself is not in the route
    const val IMPORT_ROUTINE = "import_routine"

    fun templateView(id: Long) = "template/$id/view"
    fun templateEditor(id: Long) = "template/$id"
    fun templatePick(id: Long) = "template/$id/pick"
}

// One button of the bottom bar
private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, R.string.tab_home, RiseIcons.Home),
    Tab(Routes.WORKOUTS, R.string.tab_workouts, RiseIcons.Dumbbell),
    Tab(Routes.STATS, R.string.tab_stats, RiseIcons.Chart),
    Tab(Routes.PROFILE, R.string.tab_profile, RiseIcons.Person)
)

private val tabRoutes = tabs.map { it.route }.toSet()

// True when the move is from one tab to another (not into or out of a page)
private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch() =
    initialState.destination.route in tabRoutes && targetState.destination.route in tabRoutes

// The pages that share an element with the page they open or come back to (see
// SharedElements.kt): a routine card and its overview, a catalogue row and the exercise page,
// a history card and its workout. Between two of them the page must not slide: the shared
// title or picture does the moving, and the rest only fades, or both movements would fight.
private val sharedRoutes = setOf(
    Routes.WORKOUTS, Routes.TEMPLATE_VIEW,
    Routes.EXERCISES, Routes.PICK_EXERCISE, Routes.REPLACE_EXERCISE, Routes.TEMPLATE_PICK,
    Routes.EXERCISE_DETAIL,
    Routes.HISTORY, Routes.HISTORY_DETAIL
)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isSharedMove() =
    initialState.destination.route in sharedRoutes && targetState.destination.route in sharedRoutes

// Like `composable`, but the page also hands over its `AnimatedContentScope`, so its elements
// can be shared with the next page (see SharedElements.kt)
private fun NavGraphBuilder.sharedComposable(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit
) {
    composable(route, arguments) { entry ->
        CompositionLocalProvider(LocalNavVisibilityScope provides this) {
            content(entry)
        }
    }
}

// How screens enter and leave. Tabs are siblings, so they only fade. A page opened from a tab
// slides in from the right by a quarter of the width (short and light, not a full-screen
// swipe) and slides back out when you return. The leaving screen fades quickly and the new one
// fades in a moment later, so the two never overlap in a muddle.
private val screenEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    val fade = fadeIn(tween(Motion.MEDIUM, delayMillis = 60))
    if (isTabSwitch() || isSharedMove()) fade else fade + slideInHorizontally(Motion.medium()) { it / 4 }
}
private val screenExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    val fade = fadeOut(tween(100))
    if (isTabSwitch() || isSharedMove()) fade else fade + slideOutHorizontally(Motion.medium()) { -it / 8 }
}
// The two "pop" transitions are also what the back GESTURE (swiping from the edge of the
// screen) plays. While the finger is down, Compose does not run the animation: it SCRUBS it,
// like dragging the handle of a video, so the page follows the finger: the page you are
// leaving fades out and shrinks a little in step with how far you have dragged, and the page
// behind it comes to life under it. Let go before the middle and the gesture is cancelled:
// the animation runs back by itself and the page is as it was. Let go after it and it
// finishes by itself. For that to feel right, these two are linear and use the whole
// duration (a short fade here would be over after a thumb's width of dragging). With the
// back button, the same animation simply plays by itself.
//
// Coming back from a page that shared an element (a routine, an exercise, a workout) is the
// exception. The page you leave is full of opaque cards, so while it fades out slowly it
// keeps covering the list under it, and the title flies over a half-hidden list. So there the
// page you leave fades out FAST (it is gone after a short moment, like a blink), and the page
// you return to is simply already there, so the title has a clear place to land.
private val screenPopEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    val fade = fadeIn(tween(Motion.MEDIUM, easing = LinearEasing), initialAlpha = 0.4f)
    when {
        isSharedMove() -> EnterTransition.None
        isTabSwitch() -> fade
        else -> fade + slideInHorizontally(tween(Motion.MEDIUM, easing = LinearEasing)) { -it / 8 }
    }
}
private val screenPopExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    val fade = fadeOut(tween(Motion.MEDIUM, easing = LinearEasing))
    when {
        isSharedMove() -> fadeOut(tween(Motion.SHORT, easing = LinearEasing))
        isTabSwitch() -> fade
        else -> fade + scaleOut(tween(Motion.MEDIUM, easing = LinearEasing), targetScale = 0.94f) +
            slideOutHorizontally(tween(Motion.MEDIUM, easing = LinearEasing)) { it / 4 }
    }
}

// The root of the app. The layout around it is what lets a title or a picture fly from one
// page to the next (see SharedElements.kt); everything else is in RiseAppContent.
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun RiseApp(incomingFile: Uri? = null, onIncomingHandled: () -> Unit = {}) {
    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            RiseAppContent(incomingFile, onIncomingHandled)
        }
    }
}

// Bottom bar + the screen of the current route.
// `incomingFile` is a routine file that another app asked to open with this one.
@Composable
private fun RiseAppContent(incomingFile: Uri?, onIncomingHandled: () -> Unit) {
    // Remembers the stack of screens the user has visited (for the back button)
    val navController = rememberNavController()

    // Shows the import screen for a routine file (opened from outside, or picked in Workouts)
    val openRoutineFile: (Uri) -> Unit = { uri ->
        RiseApplication.instance.pendingRoutineUri = uri
        navController.navigate(Routes.IMPORT_ROUTINE)
    }
    LaunchedEffect(incomingFile) {
        if (incomingFile != null) {
            openRoutineFile(incomingFile)
            onIncomingHandled()
        }
    }

    // Observing the back stack makes the bar redraw when the screen changes
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Created here, outside the NavHost, so it belongs to the whole app: it checks for a new
    // version once when the app opens, and Home and Profile both see the same answer.
    val updateViewModel: UpdateViewModel = viewModel(factory = UpdateViewModel.Factory)
    val updateState by updateViewModel.state.collectAsState()
    val releaseNotes by updateViewModel.notes.collectAsState()
    // Set when the user taps the notice on Home, so Profile scrolls to the update button
    var showUpdate by remember { mutableStateOf(false) }
    // The pop-up about a new version is offered once per run of the app. `rememberSaveable`
    // keeps it across a rotation, so closing the pop-up is not undone by turning the phone.
    var updateOffered by rememberSaveable { mutableStateOf(false) }

    // Opens a tab the way the bottom bar does (also used by "See stats" on Home)
    val openTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            // Tabs do not pile up: going back from any tab returns to Home
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            // Tapping the current tab again does not open a copy
            launchSingleTop = true
            // Coming back to a tab restores what it showed before
            restoreState = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            // Hidden on full-screen pages such as the active workout
            if (tabs.any { it.route == currentRoute }) {
                RiseBottomBar(currentRoute = currentRoute, onSelect = openTab)
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(innerPadding),
            enterTransition = screenEnter,
            exitTransition = screenExit,
            popEnterTransition = screenPopEnter,
            popExitTransition = screenPopExit
        ) {
            composable(Routes.HOME) {
                // Screens receive plain lambdas, not the navController
                HomeScreen(
                    onOpenWorkout = { navController.navigate(Routes.WORKOUT) },
                    onOpenHistory = { navController.navigate(Routes.HISTORY) },
                    onOpenStats = { openTab(Routes.STATS) }
                )
            }
            sharedComposable(Routes.WORKOUTS) {
                WorkoutsScreen(
                    onOpenTemplate = { navController.navigate(Routes.templateView(it)) },
                    onEditTemplate = { navController.navigate(Routes.templateEditor(it)) },
                    onOpenCatalogue = { navController.navigate(Routes.EXERCISES) },
                    onOpenHistory = { navController.navigate(Routes.HISTORY) },
                    onImportFile = openRoutineFile,
                    onWorkoutStarted = { navController.navigate(Routes.WORKOUT) }
                )
            }
            composable(Routes.STATS) {
                StatsScreen(onOpenExercise = { navController.navigate(Routes.exerciseDetail(it)) })
            }
            composable(Routes.PROFILE) {
                ProfileScreen(
                    updateState = updateState,
                    currentVersion = updateViewModel.currentVersion,
                    onCheckUpdate = {
                        // The user is already looking at the update button: no pop-up needed
                        updateOffered = true
                        updateViewModel.check(manual = true)
                    },
                    releaseNotes = releaseNotes,
                    onLoadReleaseNotes = updateViewModel::loadNotes,
                    onDownloadUpdate = updateViewModel::download,
                    scrollToUpdate = showUpdate,
                    onScrolledToUpdate = { showUpdate = false }
                )
            }

            composable(Routes.IMPORT_ROUTINE) {
                ImportRoutineScreen(
                    onBack = { navController.popBackStack() },
                    // The new routine replaces the import screen, so back returns to the list
                    onImported = { id ->
                        navController.navigate(Routes.templateView(id)) {
                            popUpTo(Routes.IMPORT_ROUTINE) { inclusive = true }
                        }
                    }
                )
            }
            sharedComposable(Routes.EXERCISES) {
                Column {
                    BackButton(
                        onBack = { navController.popBackStack() },
                        title = appString(R.string.exercise_catalogue)
                    )
                    ExerciseScreen(
                        onOpen = { navController.navigate(Routes.exerciseDetail(it.id)) }
                    )
                }
            }
            sharedComposable(
                route = Routes.EXERCISE_DETAIL,
                arguments = listOf(navArgument("id") { type = NavType.StringType })
            ) { entry ->
                Column {
                    BackButton(onBack = { navController.popBackStack() })
                    ExerciseDetailScreen(exerciseId = entry.arguments?.getString("id") ?: "")
                }
            }
            composable(Routes.WORKOUT) {
                Column {
                    BackButton(onBack = { navController.popBackStack() })
                    WorkoutScreen(
                        onAddExercise = { navController.navigate(Routes.PICK_EXERCISE) },
                        onReplaceExercise = { navController.navigate(Routes.replaceExercise(it)) },
                        onOpenExercise = { navController.navigate(Routes.exerciseDetail(it)) },
                        // Finishing opens the summary. It replaces the workout page, so going back
                        // from the summary does not return to a finished workout.
                        onFinished = { id ->
                            navController.navigate(Routes.workoutSummary(id)) {
                                popUpTo(Routes.WORKOUT) { inclusive = true }
                            }
                        },
                        viewModel = viewModel(factory = WorkoutViewModel.Factory)
                    )
                }
            }
            composable(
                route = Routes.WORKOUT_SUMMARY,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) {
                WorkoutSummaryScreen(onDone = { navController.popBackStack() })
            }
            sharedComposable(Routes.HISTORY) {
                HistoryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenWorkout = { navController.navigate(Routes.historyDetail(it)) }
                )
            }
            sharedComposable(
                route = Routes.HISTORY_DETAIL,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) { entry ->
                PastWorkoutScreen(
                    workoutId = entry.arguments?.getLong("id") ?: 0L,
                    onBack = { navController.popBackStack() },
                    onOpenExercise = { navController.navigate(Routes.exerciseDetail(it)) },
                    // The repeated workout replaces this page, so finishing returns to the list
                    onStarted = {
                        navController.navigate(Routes.WORKOUT) {
                            popUpTo(Routes.HISTORY_DETAIL) { inclusive = true }
                        }
                    }
                )
            }
            sharedComposable(
                route = Routes.TEMPLATE_VIEW,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) { entry ->
                val templateId = entry.arguments?.getLong("id") ?: 0L
                TemplateOverviewScreen(
                    templateId = templateId,
                    onBack = { navController.popBackStack() },
                    onEdit = { navController.navigate(Routes.templateEditor(templateId)) },
                    onOpenExercise = { navController.navigate(Routes.exerciseDetail(it)) },
                    // The overview is replaced by the workout, so finishing goes back to the list
                    onStarted = {
                        navController.navigate(Routes.WORKOUT) {
                            popUpTo(Routes.TEMPLATE_VIEW) { inclusive = true }
                        }
                    },
                    onDeleted = { navController.popBackStack() }
                )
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
                        onOpenExercise = { navController.navigate(Routes.exerciseDetail(it)) },
                        // The overview below it would show a missing routine, so skip both
                        onDeleted = { navController.popBackStack(Routes.WORKOUTS, inclusive = false) }
                    )
                }
            }
            sharedComposable(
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
                    BackButton(
                        onBack = { navController.popBackStack() },
                        title = appString(R.string.add_exercise)
                    )
                    EmptyNote(
                        appString(R.string.tap_to_add),
                        modifier = Modifier.padding(horizontal = ScreenPadding)
                    )
                    ExerciseScreen(
                        onOpen = { navController.navigate(Routes.exerciseDetail(it.id)) },
                        onPick = { exercise ->
                            editorViewModel.addExercise(exercise.id)
                            navController.popBackStack()
                        }
                    )
                }
            }
            sharedComposable(
                route = Routes.REPLACE_EXERCISE,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) { entry ->
                val workoutEntryId = entry.arguments?.getLong("id") ?: 0L
                // Same idea as PICK_EXERCISE: the workout screen's ViewModel saves the change
                val workoutEntry = remember(entry) { navController.getBackStackEntry(Routes.WORKOUT) }
                val workoutViewModel: WorkoutViewModel = viewModel(
                    viewModelStoreOwner = workoutEntry,
                    factory = WorkoutViewModel.Factory
                )
                Column {
                    BackButton(
                        onBack = { navController.popBackStack() },
                        title = appString(R.string.replace_exercise)
                    )
                    EmptyNote(
                        appString(R.string.tap_to_replace),
                        modifier = Modifier.padding(horizontal = ScreenPadding)
                    )
                    ExerciseScreen(
                        onOpen = { navController.navigate(Routes.exerciseDetail(it.id)) },
                        onPick = { exercise ->
                            workoutViewModel.replaceExercise(workoutEntryId, exercise.id)
                            navController.popBackStack()
                        }
                    )
                }
            }
            sharedComposable(Routes.PICK_EXERCISE) {
                // The workout screen is still on the back stack, so we borrow ITS ViewModel.
                // That way the pick is saved by the same object that shows the workout.
                val workoutEntry = remember(it) { navController.getBackStackEntry(Routes.WORKOUT) }
                val workoutViewModel: WorkoutViewModel = viewModel(
                    viewModelStoreOwner = workoutEntry,
                    factory = WorkoutViewModel.Factory
                )
                Column {
                    BackButton(
                        onBack = { navController.popBackStack() },
                        title = appString(R.string.add_exercise)
                    )
                    EmptyNote(
                        appString(R.string.tap_to_add),
                        modifier = Modifier.padding(horizontal = ScreenPadding)
                    )
                    ExerciseScreen(
                        onOpen = { navController.navigate(Routes.exerciseDetail(it.id)) },
                        onPick = { exercise ->
                            workoutViewModel.addExercise(exercise.id)
                            navController.popBackStack()
                        }
                    )
                }
            }
        }
    }

    // Offered once, when the automatic check at start-up finds a newer version
    val available = (updateState as? UpdateUiState.Available)?.release
    if (available != null && !updateOffered && currentRoute in tabRoutes) {
        UpdateDialog(
            release = available,
            onSee = {
                updateOffered = true
                showUpdate = true
                openTab(Routes.PROFILE)
            },
            onLater = { updateOffered = true }
        )
    }
}

// The pop-up that announces a new version. Only the automatic check opens it (see
// `updateOffered` in RiseApp), and only while the user is on a tab, never in the middle of a
// workout. "See update" opens the Profile at the update button; "Later" just closes it.
@Composable
private fun UpdateDialog(release: LatestRelease, onSee: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text(appString(R.string.update_available_title)) },
        text = { Text(appString(R.string.update_popup_text, release.version)) },
        confirmButton = { TextButton(onClick = onSee) { Text(appString(R.string.update_popup_see)) } },
        dismissButton = { TextButton(onClick = onLater) { Text(appString(R.string.update_popup_later)) } }
    )
}

// The bar at the top of pages without a bottom bar
@Composable
fun BackButton(onBack: () -> Unit, title: String? = null) {
    TopBar(onBack = onBack, title = title)
}

// Our own bottom bar: an icon and a short name per tab. The open tab is drawn in the accent,
// with a short line above it.
@Composable
private fun RiseBottomBar(currentRoute: String?, onSelect: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    Column(modifier = Modifier.background(colors.background)) {
        Hairline()
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(64.dp)
        ) {
            val tabWidth = maxWidth / tabs.size
            val lineWidth = 28.dp
            // The line slides to the open tab with a soft spring instead of jumping
            val lineX by animateDpAsState(
                targetValue = tabWidth * selectedIndex + (tabWidth - lineWidth) / 2,
                animationSpec = Motion.rise(),
                label = "tabLine"
            )
            Row(modifier = Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, tab ->
                    val selected = index == selectedIndex
                    // The colour fades from one tab to the other
                    val tint by animateColorAsState(
                        targetValue = if (selected) colors.primary else colors.onSurfaceVariant,
                        animationSpec = Motion.short(),
                        label = "tabTint"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            // `selectable` with Role.Tab tells TalkBack "tab, selected" or
                            // "tab, not selected"; a plain clickable would only say "button"
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = { onSelect(tab.route) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Keeps the icon where it was when the line was part of each tab
                        Box(Modifier.height(3.dp))
                        Box(Modifier.weight(1f))
                        Icon(tab.icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                        Text(
                            appString(tab.label),
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Box(Modifier.weight(1f))
                    }
                }
            }
            // One line for the whole bar. `offset { }` with a lambda moves it while drawing,
            // without composing the bar again on every frame of the animation.
            Box(
                modifier = Modifier
                    .offset { IntOffset(lineX.roundToPx(), 0) }
                    .width(lineWidth)
                    .height(3.dp)
                    .clip(RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp))
                    .background(colors.primary)
            )
        }
    }
}
