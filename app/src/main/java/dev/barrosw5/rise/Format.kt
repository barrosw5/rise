package dev.barrosw5.rise

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import java.text.DecimalFormat

// 22.5 -> "22,5" (or "22.5", following the app's language); 20.0 -> "20"
fun formatNumber(number: Double): String = DecimalFormat("#.##").format(number)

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

// A small square picture of an exercise, or an empty grey square when it has none,
// so rows stay aligned.
@Composable
fun ExerciseThumb(path: String?, size: Dp = 56.dp, modifier: Modifier = Modifier) {
    if (path != null) {
        ExerciseImage(path = path, modifier = modifier.size(size).clip(RoundedCornerShape(8.dp)))
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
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
    contentScale: ContentScale = ContentScale.Crop,
    background: Color = MaterialTheme.colorScheme.surfaceVariant
) {
    val imageStore = (LocalContext.current.applicationContext as RiseApplication).imageStore
    AsyncImage(
        model = imageStore.modelFor(path),
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier.background(background)
    )
}
