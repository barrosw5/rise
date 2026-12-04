package dev.barrosw5.rise

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

// Rise draws its own icons instead of using the Material set. Each one is a few lines on a
// 24 x 24 grid, drawn with round ends, the same thickness everywhere. Black here is only a
// placeholder: Icon(tint = ...) paints them in the colour of the moment.
object RiseIcons {

    // Builds an icon from one or more stroked paths
    private fun icon(name: String, stroke: Float = 2f, vararg paths: PathBuilder.() -> Unit) =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            paths.forEach { draw ->
                path(
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = stroke,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                    pathBuilder = draw
                )
            }
        }.build()

    // The same, but filled (a solid shape)
    private fun solid(name: String, draw: PathBuilder.() -> Unit) =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = SolidColor(Color.Black),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = draw
            )
        }.build()

    // The Rise mark: three bars going up. It is also the Home tab.
    val Rise: ImageVector = icon(
        "Rise", 3f,
        { moveTo(5f, 20f); lineTo(5f, 15f) },
        { moveTo(12f, 20f); lineTo(12f, 10f) },
        { moveTo(19f, 20f); lineTo(19f, 4.5f) }
    )

    // A little house: roof, walls and a door. It is the Home tab.
    val Home: ImageVector = icon(
        "Home", 2f,
        { moveTo(3f, 11f); lineTo(12f, 3.5f); lineTo(21f, 11f) },
        { moveTo(5.5f, 9.5f); lineTo(5.5f, 20f); lineTo(18.5f, 20f); lineTo(18.5f, 9.5f) },
        { moveTo(10f, 20f); lineTo(10f, 14f); lineTo(14f, 14f); lineTo(14f, 20f) }
    )

    // A dumbbell seen from the front: bar, two plates on each side
    val Dumbbell: ImageVector = icon(
        "Dumbbell", 2f,
        { moveTo(7f, 12f); lineTo(17f, 12f) },
        { moveTo(7f, 7f); lineTo(7f, 17f) },
        { moveTo(17f, 7f); lineTo(17f, 17f) },
        { moveTo(4f, 9f); lineTo(4f, 15f) },
        { moveTo(20f, 9f); lineTo(20f, 15f) },
        { moveTo(2f, 12f); lineTo(4f, 12f) },
        { moveTo(20f, 12f); lineTo(22f, 12f) }
    )

    // Axes and a line that climbs
    val Chart: ImageVector = icon(
        "Chart", 2f,
        { moveTo(4f, 4f); lineTo(4f, 20f); lineTo(20f, 20f) },
        { moveTo(8f, 15f); lineTo(12f, 10.5f); lineTo(15f, 13.5f); lineTo(20f, 7f) }
    )

    // Head and shoulders
    val Person: ImageVector = icon(
        "Person", 2f,
        {
            moveTo(16f, 8f)
            arcToRelative(4f, 4f, 0f, true, true, -8f, 0f)
            arcToRelative(4f, 4f, 0f, true, true, 8f, 0f)
        },
        {
            moveTo(4.5f, 20f)
            curveTo(5.5f, 16f, 8.5f, 14f, 12f, 14f)
            curveTo(15.5f, 14f, 18.5f, 16f, 19.5f, 20f)
        }
    )

    private val starPoints = listOf(
        12f to 3.1f, 14.41f to 9.28f, 21.04f to 9.66f, 15.9f to 13.87f, 17.58f to 20.29f,
        12f to 16.7f, 6.42f to 20.29f, 8.1f to 13.87f, 2.96f to 9.66f, 9.59f to 9.28f
    )

    private fun PathBuilder.star() {
        moveTo(starPoints[0].first, starPoints[0].second)
        starPoints.drop(1).forEach { (x, y) -> lineTo(x, y) }
        close()
    }

    // Favourite routine: an empty star, or a full one
    val Star: ImageVector = icon("Star", 1.8f, { star() })
    val StarFilled: ImageVector = solid("StarFilled") { star() }

    val Plus: ImageVector = icon(
        "Plus", 2.2f,
        { moveTo(12f, 5f); lineTo(12f, 19f) },
        { moveTo(5f, 12f); lineTo(19f, 12f) }
    )

    val Minus: ImageVector = icon("Minus", 2.2f, { moveTo(5f, 12f); lineTo(19f, 12f) })

    val Back: ImageVector = icon("Back", 2.2f, { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) })

    val ChevronRight: ImageVector =
        icon("ChevronRight", 2.2f, { moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f) })

    val ChevronUp: ImageVector =
        icon("ChevronUp", 2.2f, { moveTo(6f, 15f); lineTo(12f, 9f); lineTo(18f, 15f) })

    val ChevronDown: ImageVector =
        icon("ChevronDown", 2.2f, { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) })

    val Close: ImageVector = icon(
        "Close", 2.2f,
        { moveTo(6f, 6f); lineTo(18f, 18f) },
        { moveTo(18f, 6f); lineTo(6f, 18f) }
    )

    val Check: ImageVector =
        icon("Check", 2.4f, { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) })

    // A stopwatch: dial, hand and the button on top
    val Timer: ImageVector = icon(
        "Timer", 2f,
        {
            moveTo(19f, 13f)
            arcToRelative(7f, 7f, 0f, true, true, -14f, 0f)
            arcToRelative(7f, 7f, 0f, true, true, 14f, 0f)
        },
        { moveTo(12f, 13f); lineTo(12f, 9.5f) },
        { moveTo(10f, 3f); lineTo(14f, 3f) },
        { moveTo(12f, 3f); lineTo(12f, 6f) }
    )

    val Search: ImageVector = icon(
        "Search", 2f,
        {
            moveTo(17f, 11f)
            arcToRelative(6f, 6f, 0f, true, true, -12f, 0f)
            arcToRelative(6f, 6f, 0f, true, true, 12f, 0f)
        },
        { moveTo(15.5f, 15.5f); lineTo(20f, 20f) }
    )

    val Trash: ImageVector = icon(
        "Trash", 2f,
        { moveTo(4f, 7f); lineTo(20f, 7f) },
        { moveTo(9f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 7f) },
        { moveTo(6f, 7f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 7f) }
    )

    // Start a workout
    val Play: ImageVector = solid("Play") {
        moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
    }

    // Repeat the last workout: two arrows chasing each other
    val Repeat: ImageVector = icon(
        "Repeat", 2f,
        { moveTo(17f, 3f); lineTo(20f, 6f); lineTo(17f, 9f) },
        { moveTo(4f, 11f); lineTo(4f, 10f); arcToRelative(4f, 4f, 0f, false, true, 4f, -4f); lineTo(20f, 6f) },
        { moveTo(7f, 21f); lineTo(4f, 18f); lineTo(7f, 15f) },
        { moveTo(20f, 13f); lineTo(20f, 14f); arcToRelative(4f, 4f, 0f, false, true, -4f, 4f); lineTo(4f, 18f) }
    )

    // The GitHub mark. Unlike the others it is a ready-made shape (24 x 24, from Simple Icons),
    // given as SVG path text and read by PathParser.
    val GitHub: ImageVector = ImageVector.Builder(
        name = "GitHub",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        addPath(
            pathData = PathParser().parsePathString(GITHUB_PATH).toNodes(),
            fill = SolidColor(Color.Black)
        )
    }.build()

    private const val GITHUB_PATH =
        "M12 .297c-6.63 0-12 5.373-12 12 0 5.303 3.438 9.8 8.205 11.385.6.113.82-.258.82-.577 " +
            "0-.285-.01-1.04-.015-2.04-3.338.724-4.042-1.61-4.042-1.61C4.422 18.07 3.633 17.7 " +
            "3.633 17.7c-1.087-.744.084-.729.084-.729 1.205.084 1.838 1.236 1.838 1.236 1.07 " +
            "1.835 2.809 1.305 3.495.998.108-.776.417-1.305.76-1.605-2.665-.3-5.466-1.332-5.466-5.93 " +
            "0-1.31.465-2.38 1.235-3.22-.135-.303-.54-1.523.105-3.176 0 0 1.005-.322 3.3 1.23.96-.267 " +
            "1.98-.399 3-.405 1.02.006 2.04.138 3 .405 2.28-1.552 3.285-1.23 3.285-1.23.645 1.653.24 " +
            "2.873.12 3.176.765.84 1.23 1.91 1.23 3.22 0 4.61-2.805 5.625-5.475 5.92.42.36.81 1.096.81 " +
            "2.22 0 1.606-.015 2.896-.015 3.286 0 .315.21.69.825.57C20.565 22.092 24 17.592 24 " +
            "12.297c0-6.627-5.373-12-12-12"

    val Edit: ImageVector = icon(
        "Edit", 2f,
        { moveTo(4f, 20f); lineTo(8f, 19f); lineTo(19f, 8f); lineTo(16f, 5f); lineTo(5f, 16f); close() },
        { moveTo(14f, 7f); lineTo(17f, 10f) }
    )

    // Share: an arrow leaving an open box
    val Share: ImageVector = icon(
        "Share", 2f,
        { moveTo(12f, 15f); lineTo(12f, 3.5f) },
        { moveTo(8f, 7.5f); lineTo(12f, 3.5f); lineTo(16f, 7.5f) },
        { moveTo(5f, 12f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 12f) }
    )

    // Three dots on top of each other: "more options". A zero-length line with round ends is a dot.
    val MoreVertical: ImageVector = icon(
        "MoreVertical", 3.2f,
        { moveTo(12f, 5f); lineTo(12f, 5.01f) },
        { moveTo(12f, 12f); lineTo(12f, 12.01f) },
        { moveTo(12f, 19f); lineTo(12f, 19.01f) }
    )

    // A record: a small trophy cup
    val Trophy: ImageVector = icon(
        "Trophy", 2f,
        { moveTo(7f, 4f); lineTo(17f, 4f); lineTo(17f, 9f); arcToRelative(5f, 5f, 0f, false, true, -10f, 0f); close() },
        { moveTo(7f, 6f); lineTo(4f, 6f); lineTo(4f, 8f); arcToRelative(3f, 3f, 0f, false, false, 3f, 3f) },
        { moveTo(17f, 6f); lineTo(20f, 6f); lineTo(20f, 8f); arcToRelative(3f, 3f, 0f, false, true, -3f, 3f) },
        { moveTo(12f, 14f); lineTo(12f, 17f) },
        { moveTo(8f, 20f); lineTo(16f, 20f) }
    )

    // A calendar page
    val Calendar: ImageVector = icon(
        "Calendar", 2f,
        { moveTo(4f, 6f); lineTo(20f, 6f); lineTo(20f, 20f); lineTo(4f, 20f); close() },
        { moveTo(4f, 10f); lineTo(20f, 10f) },
        { moveTo(8f, 3f); lineTo(8f, 6f) },
        { moveTo(16f, 3f); lineTo(16f, 6f) }
    )

    // A list of exercises (the catalogue)
    val List: ImageVector = icon(
        "List", 2f,
        { moveTo(9f, 6f); lineTo(20f, 6f) },
        { moveTo(9f, 12f); lineTo(20f, 12f) },
        { moveTo(9f, 18f); lineTo(20f, 18f) },
        { moveTo(4f, 6f); lineTo(5f, 6f) },
        { moveTo(4f, 12f); lineTo(5f, 12f) },
        { moveTo(4f, 18f); lineTo(5f, 18f) }
    )

    // Body weight: a scale
    val Scale: ImageVector = icon(
        "Scale", 2f,
        { moveTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(4f, 20f); close() },
        { moveTo(8f, 10f); arcToRelative(4.5f, 4.5f, 0f, false, true, 8f, 0f) },
        { moveTo(12f, 10f); lineTo(13.5f, 7.5f) }
    )
}
