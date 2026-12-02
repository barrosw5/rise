package dev.barrosw5.rise

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

// 30 -> "30 s", 300 -> "5 min", 90 -> "1 min 30 s"
fun formatDuration(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return when {
        minutes == 0 -> "$seconds s"
        seconds == 0 -> "$minutes min"
        else -> "$minutes min $seconds s"
    }
}

// BODY_ONLY -> "Body only", LOWER_BACK -> "Lower back"
fun Enum<*>.pretty(): String =
    name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

// A small square picture of an exercise, or an empty grey square when it has none,
// so rows stay aligned.
@Composable
fun ExerciseThumb(path: String?, size: Dp = 56.dp, modifier: Modifier = Modifier) {
    if (path != null) {
        ExerciseImage(path = path, modifier = modifier.size(size))
    } else {
        Box(
            modifier = modifier
                .size(size)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
    }
}

// Shows one exercise image. The grey background is what you see while it loads,
// or when there is no Internet and the image was never opened before.
@Composable
fun ExerciseImage(
    path: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val imageStore = (LocalContext.current.applicationContext as RiseApplication).imageStore
    AsyncImage(
        model = imageStore.modelFor(path),
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant)
    )
}
