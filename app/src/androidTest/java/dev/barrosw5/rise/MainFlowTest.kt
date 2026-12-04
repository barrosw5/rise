package dev.barrosw5.rise

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

// The main flow of the app, on the emulator: open a routine, train, finish, see the summary.
// Each test starts from the same demo data (DemoData.kt), in English, so what a test expects
// never depends on what an earlier test left behind.
//
// Run them with `.\ui-tests.ps1`, or from Android Studio (right-click the class, Run).
@RunWith(AndroidJUnit4::class)
class MainFlowTest : AppUiTest() {

    @Before
    fun demoData() {
        DemoData.import(pushName = "Push A", pullName = "Pull A", legsName = "Legs A")
    }

    // The whole point of the app: start a routine, log a set, finish, and land on the summary
    @Test
    fun trainFromARoutineAndSeeTheSummary() {
        launchApp().use {
            tab(R.string.tab_workouts)
            tap("Push A")
            tap(label(R.string.workout_start_here))

            // The workout is open, on its first exercise: log the first set
            tap(label(R.string.finished_set))
            // The rest timer starts (the routine asks for 2 minutes): skip it
            tap(label(R.string.skip))
            // The workout can be finished at any moment
            tap(label(R.string.finish_workout))

            // The summary says what was done: one set, of the exercise that was started with
            waitForText(label(R.string.summary_title))
            compose.onNodeWithText(label(R.string.summary_title)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.summary_log)).assertIsDisplayed()
            assertTrue(hasTextNow("Bench Press", substring = true))

            // "Done" leaves the summary and does not go back to a finished workout
            tap(label(R.string.summary_done))
            compose.onAllNodes(hasText(label(R.string.tab_workouts)) and hasClickAction()).onFirst().assertIsDisplayed()
            assertFalse(hasTextNow(label(R.string.summary_title)))
        }
    }

    // A routine shows its exercises, an exercise opens its page, and back returns to the
    // routine (this is the path of the shared title and picture, so it also guards them)
    @Test
    fun openARoutineThenAnExerciseAndGoBack() {
        launchApp().use {
            tab(R.string.tab_workouts)
            tap("Push A")
            // The routine lists its exercises and offers to start
            waitForText("Bench Press", substring = true)
            compose.onNodeWithText(label(R.string.workout_start_here)).assertIsDisplayed()

            // The row says the full name ("Barbell Bench Press - Medium Grip")
            tap("Bench Press", substring = true)
            // The exercise page shows its progress section, from the demo history
            waitForText(label(R.string.about_exercise))

            Espresso.pressBack()
            settle()
            compose.onNodeWithText(label(R.string.workout_start_here)).assertIsDisplayed()
        }
    }

    // The two halves of the Profile: Preferences first, and Data on demand
    @Test
    fun profileHasPreferencesAndData() {
        launchApp().use {
            tab(R.string.tab_profile)
            compose.onNodeWithText(label(R.string.appearance)).assertIsDisplayed()
            assertFalse(hasTextNow(label(R.string.backup_title)))

            tap(label(R.string.profile_tab_data))
            waitForText(label(R.string.backup_title))
            assertFalse(hasTextNow(label(R.string.appearance)))
        }
    }

    // With no workout open, the main action is pinned on Home, and it opens an empty workout
    @Test
    fun startAnEmptyWorkoutFromHome() {
        launchApp().use {
            settle()
            tap(label(R.string.home_start_empty))
            // The bottom bar is gone and the workout page offers to add an exercise
            waitForText(label(R.string.add_exercise))
            assertFalse(hasTextNow(label(R.string.home_start_empty)))
        }
    }
}
