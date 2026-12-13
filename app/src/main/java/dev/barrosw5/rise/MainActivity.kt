package dev.barrosw5.rise

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import dev.barrosw5.rise.ui.theme.RiseTheme
import uniffi.rise_core.greeting

class MainActivity : ComponentActivity() {

    // A routine file that another app asked to open with this one (null: nothing waiting)
    private val incomingFile = mutableStateOf<Uri?>(null)

    // True when a notification (end of a rest or of a timed set) asked to open the workout
    private val openWorkout = mutableStateOf(false)

    private fun wantsWorkout(intent: Intent?): Boolean =
        intent?.getBooleanExtra(RestAlarmReceiver.EXTRA_OPEN_WORKOUT, false) == true

    // The file an intent brings: "open with" (VIEW) puts it in `data`, "share" (SEND) in
    // EXTRA_STREAM. Null when the app was started normally.
    private fun fileFrom(intent: Intent?): Uri? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND ->
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }

    // Runs before anything is drawn: gives the activity the language chosen in the Profile
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val settings = (application as RiseApplication).settings

        // Only on a fresh start: when the screen is rebuilt (for example by a language change)
        // the same file must not be opened again
        if (savedInstanceState == null) {
            incomingFile.value = fileFrom(intent)
            openWorkout.value = wantsWorkout(intent)
        }

        // The app was already open and a notification was tapped: the same activity receives
        // the new intent here (see the flags in RestAlarmReceiver)
        addOnNewIntentListener { newIntent ->
            if (wantsWorkout(newIntent)) openWorkout.value = true
        }

        // When the language changes, rebuild the screen so every text is read again.
        // drop(1) skips the value it has right now: only real changes matter.
        lifecycleScope.launch {
            settings.language.drop(1).collect { recreate() }
        }

        setContent {
            val themeMode by settings.themeMode.collectAsState()
            val accent by settings.accent.collectAsState()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // Keeps the status and navigation bar icons readable on the chosen theme
            SideEffect {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            RiseTheme(darkTheme = darkTheme, accent = accent) {
                RiseApp(
                    incomingFile = incomingFile.value,
                    onIncomingHandled = {
                        incomingFile.value = null
                        // Forget the file in the intent, so a rebuild does not reopen it
                        intent = Intent()
                    },
                    openWorkout = openWorkout.value,
                    onOpenWorkoutHandled = {
                        openWorkout.value = false
                        intent = Intent()
                    }
                )
            }
        }
    }
}

@Composable
fun GreetingScreen(modifier: Modifier = Modifier) {
    // Compose redraws the screen when this value changes
    var message by remember { mutableStateOf("") }

    Column(modifier = modifier) {
        Button(onClick = { message = greeting("Barros") }) {
            Text("Say hi")
        }
        Text(message)
    }
}
