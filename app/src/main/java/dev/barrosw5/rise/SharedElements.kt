package dev.barrosw5.rise

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

// ---------------------------------------------------------------------------
// Shared elements: when you tap a card, the SAME title (or picture) flies from the card to
// its place on the next page, instead of the old page leaving and a new one arriving. The eye
// follows it, so you always know where the new page came from.
//
// How it works in Compose, in three pieces:
//   1. `SharedTransitionLayout` (in RiseApp) wraps the whole app. It owns an "overlay" layer
//      where the flying element is drawn above both pages.
//   2. Each page marks the element it shares with a text `key`, for example "routine-7". The
//      two pages that use the same key are matched, and Compose animates the bounds between them.
//   3. A page can only share while it is part of a navigation transition, so each destination
//      hands over its `AnimatedVisibilityScope` (see `sharedComposable` in RiseApp).
// ---------------------------------------------------------------------------

// Where the flying elements are drawn. Null outside the app's navigation (for example in a
// preview), and then the modifiers below do nothing.
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

// The visibility of the page that is on screen: it tells Compose when "this page leaves"
val LocalNavVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

// What the next page needs to draw its title and picture in its FIRST frame, before its own
// data has loaded. The page you came from saves them when you tap. Without this, the target
// of the animation would not exist yet when the animation starts, and nothing would fly.
// It is only a hint to make the animation work: the page always shows the real data once it
// arrives, so a missing or old hint is harmless.
object SharedHints {
    private val values = mutableMapOf<String, String>()

    fun put(key: String, value: String?) {
        if (value != null) values[key] = value
    }

    fun get(key: String): String? = values[key]
}

// A shared piece of text. Text changes size between pages (a list title becomes a page
// title), so it uses `sharedBounds`: the text is scaled to fit its new bounds while it flies.
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedBoundsOf(key: String): Modifier {
    val transition = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalNavVisibilityScope.current ?: return this
    return with(transition) {
        this@sharedBoundsOf.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = visibility
        )
    }
}

// A shared picture. The same picture is on both pages, so it moves and grows (`sharedElement`).
// Put it BEFORE the size modifiers, so the size is part of what is animated.
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedElementOf(key: String): Modifier {
    val transition = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalNavVisibilityScope.current ?: return this
    return with(transition) {
        this@sharedElementOf.sharedElement(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = visibility
        )
    }
}
