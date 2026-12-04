package dev.barrosw5.rise

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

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

// Shows its content by rising into place: it fades in, slides up a little and makes room for
// itself. With `animate = false` the content is simply there from the first frame, which is
// what you want for things that were already on screen when the page opened.
@Composable
fun RiseIn(animate: Boolean = true, content: @Composable () -> Unit) {
    // Starts hidden only when it has to animate; the effect then flips it to visible
    var visible by remember { mutableStateOf(!animate) }
    LaunchedEffect(Unit) { visible = true }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(Motion.medium()) +
            slideInVertically(Motion.medium()) { it / 2 } +
            expandVertically(Motion.medium())
    ) {
        content()
    }
}
