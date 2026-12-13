package dev.barrosw5.rise

import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable as navComposable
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

    // The month calendar, opened from the week on Home
    const val CALENDAR = "calendar"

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

// How tall the bottom bar is, with the space of the system navigation bar included. It is
// measured by the bar (see RiseAppContent) and read by the tab pages, which leave that much
// room free at the bottom, so the bar stays visible under them.
private val LocalTabBarHeight = compositionLocalOf { mutableStateOf(0.dp) }

// Every page gets a solid background (the same colour as the app's). With the pages moving as
// a whole, one on top of the other, a page without a background would let the one under it
// show through the gaps between its cards.
//
// The bottom bar is always there, UNDER the pages, and it is the pages that decide whether
// they cover it. A tab page stops above the bar (so the bar shows under it); every other page
// is full-screen and covers it. That way, when you open a page, it slides in over the bar
// like over everything else, and when you go back (or drag it back with the gesture), the bar
// is uncovered by the same movement: it needs no animation of its own.
//
// This replaces the `composable` of the navigation library in this file: it is imported under
// another name above, so every `composable(...)` below is this one and none had to change.
private fun NavGraphBuilder.composable(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable (NavBackStackEntry) -> Unit
) {
    navComposable(route, arguments) { entry ->
        val isTab = route in tabRoutes
        val bars = WindowInsets.systemBars
        Box(
            Modifier
                .fillMaxSize()
                // A tab page leaves the room of the bar at the bottom: the padding comes BEFORE
                // the background, so the background does not paint over the bar
                .then(if (isTab) Modifier.padding(bottom = LocalTabBarHeight.current.value) else Modifier)
                .background(MaterialTheme.colorScheme.background)
                // The system bars: all of them for a full-screen page; for a tab page the bar
                // itself takes care of the bottom one
                .windowInsetsPadding(
                    if (isTab) bars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) else bars
                )
                // Taps on a page must not go through it to the bar that is under it
                .pointerInput(Unit) {}
        ) {
            // Text without a colour of its own (the titles) uses LocalContentColor. The Scaffold
            // used to set it; without one it falls back to black, unreadable in the dark theme
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                content(entry)
            }
        }
    }
}

// How screens enter and leave. Tabs are siblings, so they only cross-fade. A page opened from
// a tab (or from another page) is a whole page that PUSHES in: it slides in from the right,
// straight, as wide as the screen, and the page under it slides a little to the left (a third
// of the width, so it moves less than the one on top: that is what gives the feeling of
// depth). Nothing fades, nothing scales: the page is one solid piece.
private val screenEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (isTabSwitch()) {
        fadeIn(tween(Motion.MEDIUM, delayMillis = 60))
    } else {
        slideInHorizontally(Motion.medium()) { it }
    }
}
private val screenExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (isTabSwitch()) {
        fadeOut(tween(100))
    } else {
        slideOutHorizontally(Motion.medium()) { -it / 3 }
    }
}
// Going back is the same movement in reverse: the page on top leaves to the right, the one
// under it comes back from the left. These two are also what the back GESTURE (swiping from
// the edge of the screen) plays. While the finger is down, Compose does not run the
// animation: it SCRUBS it, like dragging the handle of a video, so the page follows the
// finger straight across the screen. Let go before the middle and the gesture is cancelled:
// the page goes back to where it was. Let go after it and it finishes by itself. For the page
// to stay under the finger, these two are linear (a curve that starts fast would run ahead
// of the finger).
private val screenPopEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (isTabSwitch()) {
        fadeIn(tween(Motion.MEDIUM, easing = LinearEasing))
    } else {
        slideInHorizontally(tween(Motion.MEDIUM, easing = LinearEasing)) { -it / 3 }
    }
}
private val screenPopExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (isTabSwitch()) {
        fadeOut(tween(Motion.MEDIUM, easing = LinearEasing))
    } else {
        slideOutHorizontally(tween(Motion.MEDIUM, easing = LinearEasing)) { it }
    }
}

// The root of the app. All it does is hand over the place where the height of the bottom bar
// is kept; the app itself is RiseAppContent.
@Composable
fun RiseApp(
    incomingFile: Uri? = null,
    onIncomingHandled: () -> Unit = {},
    // A notification asked to open the workout that is running
    openWorkout: Boolean = false,
    onOpenWorkoutHandled: () -> Unit = {}
) {
    CompositionLocalProvider(LocalTabBarHeight provides remember { mutableStateOf(0.dp) }) {
        RiseAppContent(incomingFile, onIncomingHandled, openWorkout, onOpenWorkoutHandled)
    }
}

// The bottom bar + the screen of the current route.
// `incomingFile` is a routine file that another app asked to open with this one.
@Composable
private fun RiseAppContent(
    incomingFile: Uri?,
    onIncomingHandled: () -> Unit,
    openWorkout: Boolean,
    onOpenWorkoutHandled: () -> Unit
) {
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

    // From the notification of a rest (or of a timed set): straight to the workout page, which
    // shows the rest that just ended. If the page is already in the stack (under the exercise
    // picker, for example), go back to it instead of opening a second one.
    LaunchedEffect(openWorkout) {
        if (openWorkout) {
            if (!navController.popBackStack(Routes.WORKOUT, inclusive = false)) {
                navController.navigate(Routes.WORKOUT) { launchSingleTop = true }
            }
            onOpenWorkoutHandled()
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

    // The tab that is open, or the last one that was while a full-screen page is on top of it
    // (the bar is under the page, and must keep showing the tab you will come back to)
    var lastTab by remember { mutableStateOf(Routes.HOME) }
    val barTab = currentRoute?.takeIf { it in tabRoutes } ?: lastTab
    SideEffect { lastTab = barTab }

    val barHeight = LocalTabBarHeight.current
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // The bar is drawn first, so the pages are drawn over it
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { barHeight.value = with(density) { it.height.toDp() } }
                // Under a full-screen page the bar is not on screen: a screen reader must not
                // find it there
                .then(if (currentRoute in tabRoutes) Modifier else Modifier.clearAndSetSemantics {})
        ) {
            RiseBottomBar(currentRoute = barTab, onSelect = openTab)
        }
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.fillMaxSize(),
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
                    onOpenStats = { openTab(Routes.STATS) },
                    onOpenCalendar = { navController.navigate(Routes.CALENDAR) },
                    onOpenPastWorkout = { navController.navigate(Routes.historyDetail(it)) }
                )
            }
            composable(Routes.WORKOUTS) {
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
            composable(Routes.EXERCISES) {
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
                // The workout screen draws its own top bar: the three dots (the overview of the
                // workout) live there, next to the back arrow
                WorkoutScreen(
                    onBack = { navController.popBackStack() },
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
            composable(
                route = Routes.WORKOUT_SUMMARY,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) {
                WorkoutSummaryScreen(onDone = { navController.popBackStack() })
            }
            composable(Routes.CALENDAR) {
                CalendarScreen(
                    onBack = { navController.popBackStack() },
                    // The same page as the history list opens: what was done, and "Repeat"
                    onOpenWorkout = { navController.navigate(Routes.historyDetail(it)) }
                )
            }
            composable(Routes.HISTORY) {
                HistoryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenWorkout = { navController.navigate(Routes.historyDetail(it)) }
                )
            }
            composable(
                route = Routes.HISTORY_DETAIL,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) {
                PastWorkoutScreen(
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
            composable(
                route = Routes.TEMPLATE_VIEW,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) { entry ->
                val templateId = entry.arguments?.getLong("id") ?: 0L
                TemplateOverviewScreen(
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
            composable(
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
            composable(Routes.PICK_EXERCISE) {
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
