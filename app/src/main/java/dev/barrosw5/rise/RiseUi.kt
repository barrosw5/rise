package dev.barrosw5.rise

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// The building blocks of every Rise screen. Screens use these instead of the Material
// Card/Button/Chip, so the whole app has one look and changing it is done here, once.

val PanelShape = RoundedCornerShape(12.dp)
private val ControlShape = RoundedCornerShape(10.dp)

// Space between the edge of the screen and the content, the same on every screen
val ScreenPadding = 20.dp

// The big title at the top of a screen, with an optional line under it
@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(top = 8.dp, bottom = 4.dp)) {
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(title, style = MaterialTheme.typography.headlineLarge)
    }
}

// The name of a group of things on a screen ("This week", "Favourites"), with an optional
// action on the right ("See all")
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Text(
                action,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(ControlShape)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
}

// A flat box with a thin border. `highlighted` gives it a faint wash of the accent.
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    highlighted: Boolean = false,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(PanelShape)
            .background(if (highlighted) colors.primaryContainer else colors.surfaceContainerLow)
            .border(1.dp, if (highlighted) colors.primary.copy(alpha = 0.45f) else colors.outline, PanelShape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

// The main action of a screen: filled with the accent. There should be one per screen.
@Composable
fun AccentButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    ButtonBox(
        text = text,
        icon = icon,
        onClick = onClick,
        enabled = enabled,
        background = colors.primary,
        content = colors.onPrimary,
        border = null,
        modifier = modifier
    )
}

// A secondary action: only an outline
@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    danger: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    ButtonBox(
        text = text,
        icon = icon,
        onClick = onClick,
        enabled = enabled,
        background = Color.Transparent,
        content = if (danger) colors.error else colors.onSurface,
        border = if (danger) colors.error.copy(alpha = 0.5f) else colors.outline,
        modifier = modifier
    )
}

@Composable
private fun ButtonBox(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    enabled: Boolean,
    background: Color,
    content: Color,
    border: Color?,
    modifier: Modifier
) {
    val alpha = if (enabled) 1f else 0.4f
    // The button sinks a little while a finger is on it. graphicsLayer changes how it is drawn
    // without measuring or composing it again, so this costs almost nothing.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, Motion.short(), label = "buttonScale")
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .heightIn(min = 52.dp)
            .clip(ControlShape)
            .background(background.copy(alpha = background.alpha * alpha))
            .let { if (border != null) it.border(1.dp, border, ControlShape) else it }
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content.copy(alpha = alpha), modifier = Modifier.size(20.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = content.copy(alpha = alpha))
    }
}

// A small text button, for actions that should not shout ("Undo", "+30 s")
@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    // True to centre the text in the width it is given (for actions that share a row)
    centered: Boolean = false
) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        textAlign = if (centered) TextAlign.Center else null,
        color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = modifier
            .clip(ControlShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    )
}

// A tappable icon with a big enough touch area (44 dp)
@Composable
fun IconAction(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(ControlShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.3f),
            modifier = Modifier.size(22.dp)
        )
    }
}

// A choice that can be on or off (replaces the Material FilterChip)
@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    // ONE number (0 = off, 1 = on) fades, and the three colours are mixed from it. A screen
    // like the Profile has about 25 pills, so one animation each (instead of three) makes the
    // first frame of that screen lighter. The "off" background is the accent at zero opacity
    // (not Color.Transparent, which is black at zero opacity and would darken the fade halfway).
    val on by animateFloatAsState(if (selected) 1f else 0f, Motion.short(), label = "pill")
    val background = lerp(colors.primary.copy(alpha = 0f), colors.primary, on)
    val border = lerp(colors.outline, colors.primary, on)
    val content = lerp(colors.onSurface, colors.onPrimary, on)
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = content,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(ControlShape)
            .background(background)
            .border(1.dp, border, ControlShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

// A big number with its name under it ("12 / Workouts")
@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    // For a plain whole number: the tile counts up to it instead of showing `value` at once.
    // Formatted values ("1h 30m") are passed in `value` only, and shown as they are.
    countTo: Int? = null
) {
    // Counts from 0 on first show, and from the old number to the new one when it changes
    val counted = remember { Animatable(0f) }
    if (countTo != null) {
        LaunchedEffect(countTo) { counted.animateTo(countTo.toFloat(), Motion.long()) }
    }
    Panel(modifier = modifier, padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                if (countTo != null) counted.value.roundToInt().toString() else value,
                style = MaterialTheme.typography.headlineMedium,
                color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

// A horizontal bar for "how much": accent for the part, a faint line for the rest
@Composable
fun MeterBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val fill = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    // The bar grows from empty to its value when it first appears, and glides to a new value
    // when the number changes. The Animatable is read only while drawing (inside Canvas), so
    // each frame redraws the bar and does not compose anything again.
    val shown = remember { Animatable(0f) }
    LaunchedEffect(fraction) { shown.animateTo(fraction.coerceIn(0f, 1f), Motion.long()) }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val radius = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(color = track, cornerRadius = radius)
        val width = size.width * shown.value
        if (width > 0f) {
            // Never thinner than its own height, so a small value is still a visible dot
            drawRoundRect(
                color = fill,
                size = Size(width.coerceAtLeast(size.height), size.height),
                cornerRadius = radius
            )
        }
    }
}

// The Rise logo: the three rising bars, in the accent colour
@Composable
fun RiseMark(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier.size(size)) {
        val bar = this.size.width / 5f
        val heights = listOf(0.45f, 0.72f, 1f)
        heights.forEachIndexed { index, h ->
            val barHeight = this.size.height * h
            drawRoundRect(
                color = color,
                topLeft = Offset(index * bar * 2f, this.size.height - barHeight),
                size = Size(bar, barHeight),
                cornerRadius = CornerRadius(bar / 3, bar / 3)
            )
        }
    }
}

// The bar at the top of pages opened from a tab: back arrow and the page name
@Composable
fun TopBar(
    onBack: () -> Unit,
    title: String? = null,
    // Goes on the title text itself (for example to share it with the page before)
    titleModifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconAction(RiseIcons.Back, appString(R.string.back_label), onBack)
        if (title != null) {
            // The box takes the free width; the text inside is only as wide as its words, so a
            // shared title flies with the size of the words and not of the whole bar
            Box(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = titleModifier
                )
            }
        } else {
            Box(Modifier.weight(1f))
        }
        actions()
    }
}

// How the "loading" state is shown, by order of preference:
//   1. the real structure is already on screen (title, buttons) and nothing else is needed;
//   2. nothing at all, and the content fades in when it arrives (see `fadeInIf`);
//   3. grey blocks shaped like what is coming (`Skeleton` with `SkeletonBlock`s).
// This is number 3: it appears only if loading takes more than ~150 ms (a fast load shows
// nothing, no flash of a skeleton that is gone before you see it), and a soft light sweeps
// across the blocks (the "shimmer"). It is the one infinite animation in the app, and it only
// runs while something is really loading.
//
// The light is shared: the blocks inside one `Skeleton` read the same moving number, so they
// shine together. It is a function (read while drawing), not a value, so each frame only
// redraws the blocks and does not compose the screen again.
private val LocalSweep = staticCompositionLocalOf<() -> Float> { { 0f } }

@Composable
fun Skeleton(
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(150)
        visible = true
    }
    if (!visible) return

    // 0 -> 1 again and again: where the light is on its way across. Linear, so it never
    // slows down at the edges. Restart (not reverse), so the light always travels one way.
    val sweep = rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "skeletonSweep"
    )
    val description = appString(R.string.loading)
    CompositionLocalProvider(LocalSweep provides { sweep.value }) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                // A screen reader says "Loading" instead of reading grey boxes
                .semantics { contentDescription = description },
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content
        )
    }
}

// One grey block of a `Skeleton`. Give it the size of the thing that is coming (a card, a
// tile, a chart): a placeholder with the real shape is much calmer than equal bars.
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, height: Dp = 64.dp) {
    val sweep = LocalSweep.current
    val block = MaterialTheme.colorScheme.surfaceVariant
    // The light is the block colour mixed a little towards the text colour: it works in the
    // light and dark themes without picking a colour by hand
    val light = lerp(block, MaterialTheme.colorScheme.onSurface, 0.14f)
    Box(
        modifier = modifier
            .height(height)
            .clip(PanelShape)
            // The band of light is as wide as the block and travels from fully left of it to
            // fully right of it
            .drawBehind {
                val x = (sweep() * 2f - 1f) * size.width
                drawRect(
                    Brush.horizontalGradient(
                        colors = listOf(block, light, block),
                        startX = x,
                        endX = x + size.width
                    )
                )
            }
    )
}

// The simple case: a stack of equal blocks, each the height of one row or card of the list
// that is coming
@Composable
fun LoadingSkeleton(modifier: Modifier = Modifier, rows: Int = 3, rowHeight: Dp = 64.dp) {
    Skeleton(modifier) {
        repeat(rows) { SkeletonBlock(Modifier.fillMaxWidth(), rowHeight) }
    }
}

// A whole empty screen: the stickman of the logo rises into place, a line says what is
// missing, and (optionally) one button does the obvious next thing. For a small gap inside a
// screen, use EmptyNote instead.
@Composable
fun EmptyState(
    text: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null
) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, Motion.rise()) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RiseLogo(
            size = 72.dp,
            modifier = Modifier.graphicsLayer {
                alpha = rise.value.coerceIn(0f, 1f)
                translationY = (1f - rise.value) * Motion.RISE_DISTANCE_DP.dp.toPx()
            }
        )
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionText != null && onAction != null) {
            GhostButton(actionText, onClick = onAction)
        }
    }
}

// A short empty-state line, for lists with nothing in them yet
@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(vertical = 4.dp)
    )
}

// A thin separator line
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outline)
    )
}

// Spacer of a fixed width, for rows
@Composable
fun Gap(width: Dp) = Box(Modifier.width(width))
