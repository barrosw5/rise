package dev.barrosw5.rise

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage

// BODY_ONLY -> "Body only", LOWER_BACK -> "Lower back"
fun Enum<*>.pretty(): String =
    name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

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
