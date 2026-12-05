package dev.barrosw5.rise

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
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

    // The screens that already played their entrance during this run of the app
    val played = mutableSetOf<String>()
}

// True only the first time the screen called `screen` opens after the app starts. The
// entrance of a screen is a treat for the first look; seeing it every time you switch tabs
// would only be slow. The answer is fixed for the whole visit (`remember`), and the screen is
// marked as seen a moment later, once all its items had time to play.
@Composable
fun rememberFirstVisit(screen: String): Boolean {
    val first = remember { screen !in Motion.played }
    LaunchedEffect(Unit) {
        delay(1000)
        Motion.played.add(screen)
    }
    return first
}

// One item of a screen that enters after the ones above it: it fades in and rises a little,
// `index` x 40 ms later than the first. Its space is reserved from the start (only how it is
// drawn changes), so nothing on the screen jumps while the items arrive.
@Composable
fun StaggerIn(animate: Boolean, index: Int, content: @Composable () -> Unit) {
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (animate) {
            delay(index.coerceAtMost(6) * 40L)
            progress.animateTo(1f, Motion.medium())
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = progress.value
                translationY = (1f - progress.value) * Motion.RISE_DISTANCE_DP.dp.toPx()
            }
    ) {
        content()
    }
}

// "Nothing while loading, then a short fade": with `enabled`, the element starts invisible and
// fades in over SHORT. Use it on the content of a screen that opened in its loading state;
// give `enabled = false` (the screen already had its data) and it does nothing at all, so
// coming back to a screen never replays it. `enabled` must not change while the element is
// on screen, so compute it once with `remember`.
@Composable
fun Modifier.fadeInIf(enabled: Boolean): Modifier {
    if (!enabled) return this
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, Motion.short()) }
    return this.graphicsLayer { this.alpha = alpha.value }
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
