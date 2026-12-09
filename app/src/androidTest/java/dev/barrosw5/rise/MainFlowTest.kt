package dev.barrosw5.rise

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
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
            // The workout can be finished at any moment, from the three-dot menu
            openWorkoutMenu()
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

    // Opens the three-dot menu of the workout page (it has no text: it is found by its description)
    private fun openWorkoutMenu() {
        compose.onNodeWithContentDescription(label(R.string.more_options)).performClick()
        settle()
    }

    // A timed exercise (the plank of Legs A): "Start" runs a countdown instead of asking for the
    // time afterwards, and finishing it saves the set and goes on to the rest
    @Test
    fun countDownATimedSet() {
        launchApp().use {
            tab(R.string.tab_workouts)
            tap("Legs A")
            tap(label(R.string.workout_start_here))

            // The plank is the fourth exercise of the routine
            repeat(3) {
                compose.onNodeWithContentDescription(label(R.string.next_exercise)).performClick()
                settle()
            }
            waitForText("Plank", substring = true)

            // Before it starts, the big button starts the countdown: nothing to finish yet
            compose.onNodeWithText(label(R.string.set_timer_start)).assertIsDisplayed()
            assertFalse(hasTextNow(label(R.string.finished_set)))

            // Under the big button there is only what is about this set; what is about the whole
            // workout lives in the three-dot menu
            compose.onNodeWithText(label(R.string.set_timer_log_manual)).assertIsDisplayed()
            assertFalse(hasTextNow(label(R.string.add_exercise)))
            assertFalse(hasTextNow(label(R.string.replace_exercise)))
            openWorkoutMenu()
            assertTrue(hasTextNow(label(R.string.add_exercise)))
            assertTrue(hasTextNow(label(R.string.replace_exercise)))
            assertTrue(hasTextNow(label(R.string.finish_workout)))
            Espresso.pressBack()
            settle()

            tap(label(R.string.set_timer_start))
            // Counting: finish, or add time, and the start button is gone
            waitForText(label(R.string.finished_set))
            assertTrue(hasTextNow(label(R.string.set_timer_add, 30)))
            assertFalse(hasTextNow(label(R.string.set_timer_start)))

            // Finishing saves the set (with the time that was done) and the rest begins
            tap(label(R.string.finished_set))
            waitForText(label(R.string.skip))
        }
    }

    // A routine shows its exercises, an exercise opens its page, and back returns to the
    // routine (the navigation between three levels of pages, in both directions)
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
