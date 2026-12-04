package dev.barrosw5.rise

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule

// What every UI test of the app needs: the Compose test rule, a way to start the app in a
// chosen language and theme, and a few helpers to find and tap things by their TEXT.
//
// Texts are looked up in the language the app is showing (`label`), so a test never hard-codes
// a word that is already in strings.xml: if a text is renamed, the tests follow it.
abstract class AppUiTest {

    // `createEmptyComposeRule` (and not `createAndroidComposeRule`) because the tests start the
    // activity themselves, after the language and theme are set
    @get:Rule
    val compose = createEmptyComposeRule()

    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val app get() = RiseApplication.instance

    @Before
    fun allowNotifications() {
        // The first rest timer asks for this permission with a system dialog, which would
        // cover the app and block every tap after it
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                app.packageName, Manifest.permission.POST_NOTIFICATIONS
            )
        }
    }

    // Language and theme are read when the screen opens, so they are set BEFORE it opens
    protected fun launchApp(
        language: AppLanguage = AppLanguage.ENGLISH,
        theme: ThemeMode = ThemeMode.LIGHT
    ): ActivityScenario<MainActivity> {
        app.settings.setLanguage(language)
        app.settings.setThemeMode(theme)
        return ActivityScenario.launch(MainActivity::class.java)
    }

    // The text of a string resource, in the language the app is showing
    protected fun label(id: Int, vararg args: Any): String = app.localized().getString(id, *args)

    // Lets the animations finish (the entrance of a screen takes about a second)
    protected fun settle() {
        compose.waitForIdle()
        Thread.sleep(1_300)
        compose.waitForIdle()
    }

    protected fun hasTextNow(text: String, substring: Boolean = false) =
        compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    // Waits (up to 10 s) until the text is on screen, for screens that load their data first
    protected fun waitForText(text: String, substring: Boolean = false) {
        compose.waitUntil(10_000) { hasTextNow(text, substring) }
    }

    // If a new version exists on GitHub, the update pop-up would cover the screen
    protected fun dismissUpdateDialog() {
        val later = label(R.string.update_popup_later)
        if (hasTextNow(later)) {
            compose.onNodeWithText(later).performClick()
            settle()
        }
    }

    // Taps the first thing that shows this text (a text can appear twice: a title and a button)
    protected fun tap(text: String, substring: Boolean = false) {
        dismissUpdateDialog()
        waitForText(text, substring)
        compose.onAllNodesWithText(text, substring = substring).onFirst().performClick()
        settle()
    }

    // A tab of the bottom bar. Its text also appears as a title, so it is found by being tappable.
    protected fun tab(id: Int) {
        dismissUpdateDialog()
        compose.onAllNodes(hasText(label(id)) and hasClickAction()).onFirst().performClick()
        settle()
    }
}
