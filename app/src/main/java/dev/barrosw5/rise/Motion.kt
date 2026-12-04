package dev.barrosw5.rise

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

// All the timing of the app's motion lives here, like RiseUi.kt does for the look.
// To make the whole app feel faster or slower, change the numbers in this one file.
//
// Rules of thumb: short for things you do often, longer only for rare moments.
object Motion {
    // Durations in milliseconds
    const val SHORT = 150
    const val MEDIUM = 250
    const val LONG = 400

    // A small change of state: a colour, a fade, a press
    fun <T> short(): FiniteAnimationSpec<T> = tween(SHORT, easing = FastOutSlowInEasing)

    // Content that enters or leaves: a slide, a crossfade
    fun <T> medium(): FiniteAnimationSpec<T> = tween(MEDIUM, easing = FastOutSlowInEasing)

    // Things that fill or draw themselves when a screen opens (bars, charts)
    fun <T> long(): FiniteAnimationSpec<T> = tween(LONG, easing = FastOutSlowInEasing)

    // The "rise" of the app: a soft spring that settles without bouncing
    fun <T> rise(): FiniteAnimationSpec<T> =
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    // The same spring with a little bounce, kept for the rare happy moments (a new record)
    fun <T> celebrate(): FiniteAnimationSpec<T> =
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)

    // How far (in dp) things travel when they "rise" into place
    const val RISE_DISTANCE_DP = 12
}
