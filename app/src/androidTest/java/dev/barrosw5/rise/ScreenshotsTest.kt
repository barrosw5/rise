package dev.barrosw5.rise

import android.graphics.Bitmap
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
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
class ScreenshotsTest : AppUiTest() {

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
        val pushName = if (portuguese) "Empurrar A" else "Push A"
        // The language and theme are set when the app starts (launchApp), the data before that
        app.settings.setLanguage(language)
        DemoData.import(
            pushName = pushName,
            pullName = if (portuguese) "Puxar A" else "Pull A",
            legsName = if (portuguese) "Pernas A" else "Legs A"
        )
        // A piece of the name of the first exercise of the routine, as the catalogue writes it
        val firstExercise = if (portuguese) "Supino com barra" else "Bench Press"
        val suffix = "${theme.name.lowercase()}-${language.code}"

        launchApp(language, theme).use {
            settle()
            shot("1-home-$suffix")

            tab(R.string.tab_workouts)
            shot("2-workouts-$suffix")

            // A routine, and one of its exercises
            tap(pushName)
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
            tap(pushName)
            compose.onNodeWithText(label(R.string.workout_start_here)).performClick()
            settle()
            shot("8-workout-$suffix")
        }
    }

    private fun shot(name: String) {
        dismissUpdateDialog()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
