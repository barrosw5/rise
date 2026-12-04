package dev.barrosw5.rise

import android.graphics.Bitmap
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

// Takes the screenshots of the app: the main screens, in light and dark, in English and in
// Portuguese (4 sets). It is not a test that checks anything: it is a robot that opens the
// screens with the demo data (DemoData.kt) and photographs them.
//
// It runs on the emulator through screenshots.ps1, which also picks the pictures up. The
// pictures are full-screen (status bar included), saved in the app's own folder:
//   /sdcard/Android/data/dev.barrosw5.rise/files/screenshots/{screen}-{theme}-{language}.png
@RunWith(AndroidJUnit4::class)
class ScreenshotsTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = RiseApplication.instance
    private val outDir: File by lazy {
        File(instrumentation.targetContext.getExternalFilesDir(null), "screenshots").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @Test
    fun captureEveryScreen() {
        for (language in listOf(AppLanguage.ENGLISH, AppLanguage.PORTUGUESE)) {
            for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                captureAll(language, theme)
            }
        }
    }

    private fun captureAll(language: AppLanguage, theme: ThemeMode) {
        val portuguese = language == AppLanguage.PORTUGUESE
        // Language and theme are read when the screen opens, so they are set BEFORE it opens
        app.settings.setLanguage(language)
        app.settings.setThemeMode(theme)
        val pushName = if (portuguese) "Empurrar A" else "Push A"
        DemoData.import(
            pushName = pushName,
            pullName = if (portuguese) "Puxar A" else "Pull A",
            legsName = if (portuguese) "Pernas A" else "Legs A"
        )
        // A piece of the name of the first exercise of the routine, as the catalogue writes it
        val firstExercise = if (portuguese) "Supino com barra" else "Bench Press"
        val suffix = "${theme.name.lowercase()}-${language.code}"

        ActivityScenario.launch(MainActivity::class.java).use {
            settle()
            shot("1-home-$suffix")

            tab(R.string.tab_workouts)
            shot("2-workouts-$suffix")

            // A routine, and one of its exercises
            compose.onNodeWithText(pushName).performClick()
            settle()
            shot("3-routine-$suffix")
            compose.onNode(hasText(firstExercise, substring = true, ignoreCase = true)).performClick()
            settle()
            shot("4-exercise-$suffix")
            Espresso.pressBack()
            settle()
            Espresso.pressBack()
            settle()

            tab(R.string.tab_stats)
            shot("5-stats-$suffix")

            tab(R.string.tab_profile)
            shot("6-profile-$suffix")
            compose.onNode(hasText(label(R.string.profile_tab_data)) and hasClickAction()).performClick()
            settle()
            shot("7-profile-data-$suffix")

            // Last, because a workout in progress hides the bottom bar: start the routine
            tab(R.string.tab_workouts)
            compose.onNodeWithText(pushName).performClick()
            settle()
            compose.onNodeWithText(label(R.string.workout_start_here)).performClick()
            settle()
            shot("8-workout-$suffix")
        }
    }

    // The text of a string resource in the language the app is showing
    private fun label(id: Int): String = app.localized().getString(id)

    private fun tab(id: Int) {
        compose.onNode(hasText(label(id)) and hasClickAction()).performClick()
        settle()
    }

    // Lets the animations finish (the entrance of a screen takes about a second)
    private fun settle() {
        compose.waitForIdle()
        Thread.sleep(1_300)
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        // If a new version exists on GitHub, the update pop-up would end up in the picture
        val later = label(R.string.update_popup_later)
        if (compose.onAllNodesWithText(later).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText(later).performClick()
            settle()
        }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
