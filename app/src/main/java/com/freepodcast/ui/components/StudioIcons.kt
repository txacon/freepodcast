package com.freepodcast.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Featherweight Material Outlined icon set containing only the 15 extended icons
 * used in FreePodcast, eliminating the multi-megabyte material-icons-extended dependency.
 */
object StudioIcons {

    val AlarmAdd: ImageVector by lazy {
        outlinedIcon("AlarmAdd") {
            moveTo(17.337f, 1.81f)
            lineToRelative(4.607f, 3.845f)
            lineToRelative(-1.28f, 1.535f)
            lineToRelative(-4.61f, -3.843f)
            close()
            moveTo(6.663f, 1.81f)
            lineToRelative(1.282f, 1.536f)
            lineTo(3.337f, 7.19f)
            lineToRelative(-1.28f, -1.536f)
            close()
            moveTo(12.0f, 4.0f)
            curveToRelative(-4.97f, 0.0f, -9.0f, 4.03f, -9.0f, 9.0f)
            reflectiveCurveToRelative(4.03f, 9.0f, 9.0f, 9.0f)
            reflectiveCurveToRelative(9.0f, -4.03f, 9.0f, -9.0f)
            reflectiveCurveToRelative(-4.03f, -9.0f, -9.0f, -9.0f)
            close()
            moveTo(12.0f, 20.0f)
            curveToRelative(-3.86f, 0.0f, -7.0f, -3.14f, -7.0f, -7.0f)
            reflectiveCurveToRelative(3.14f, -7.0f, 7.0f, -7.0f)
            reflectiveCurveToRelative(7.0f, 3.14f, 7.0f, 7.0f)
            reflectiveCurveToRelative(-3.14f, 7.0f, -7.0f, 7.0f)
            close()
            moveTo(13.0f, 9.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(3.0f)
            lineTo(8.0f, 12.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(3.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(-3.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-3.0f)
            close()
        }
    }

    val BatterySaver: ImageVector by lazy {
        outlinedIcon("BatterySaver") {
            moveTo(16.0f, 4.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineTo(2.0f)
            horizontalLineToRelative(-4.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(8.0f)
            curveTo(7.45f, 4.0f, 7.0f, 4.45f, 7.0f, 5.0f)
            verticalLineToRelative(16.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(8.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineTo(5.0f)
            curveTo(17.0f, 4.45f, 16.55f, 4.0f, 16.0f, 4.0f)
            close()
            moveTo(15.0f, 14.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineTo(9.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(14.0f)
            close()
        }
    }

    val Bedtime: ImageVector by lazy {
        outlinedIcon("Bedtime") {
            moveTo(9.27f, 4.49f)
            curveToRelative(-1.63f, 7.54f, 3.75f, 12.41f, 7.66f, 13.8f)
            curveTo(15.54f, 19.38f, 13.81f, 20.0f, 12.0f, 20.0f)
            curveToRelative(-4.41f, 0.0f, -8.0f, -3.59f, -8.0f, -8.0f)
            curveTo(4.0f, 8.55f, 6.2f, 5.6f, 9.27f, 4.49f)
            moveTo(11.99f, 2.01f)
            curveTo(6.4f, 2.01f, 2.0f, 6.54f, 2.0f, 12.0f)
            curveToRelative(0.0f, 5.52f, 4.48f, 10.0f, 10.0f, 10.0f)
            curveToRelative(3.71f, 0.0f, 6.93f, -2.02f, 8.66f, -5.02f)
            curveToRelative(-7.51f, -0.25f, -12.09f, -8.43f, -8.32f, -14.97f)
            curveTo(12.22f, 2.01f, 12.11f, 2.01f, 11.99f, 2.01f)
            lineTo(11.99f, 2.01f)
            close()
        }
    }

    val BookmarkAdd: ImageVector by lazy {
        outlinedIcon("BookmarkAdd") {
            moveTo(17.0f, 11.0f)
            verticalLineToRelative(6.97f)
            lineToRelative(-5.0f, -2.14f)
            lineToRelative(-5.0f, 2.14f)
            verticalLineTo(5.0f)
            horizontalLineToRelative(6.0f)
            verticalLineTo(3.0f)
            horizontalLineTo(7.0f)
            curveTo(5.9f, 3.0f, 5.0f, 3.9f, 5.0f, 5.0f)
            verticalLineToRelative(16.0f)
            lineToRelative(7.0f, -3.0f)
            lineToRelative(7.0f, 3.0f)
            verticalLineTo(11.0f)
            horizontalLineTo(17.0f)
            close()
            moveTo(21.0f, 7.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineTo(7.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineTo(5.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(3.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(7.0f)
            close()
        }
    }

    val CloudUpload: ImageVector by lazy {
        outlinedIcon("CloudUpload") {
            moveTo(19.35f, 10.04f)
            curveTo(18.67f, 6.59f, 15.64f, 4.0f, 12.0f, 4.0f)
            curveTo(9.11f, 4.0f, 6.6f, 5.64f, 5.35f, 8.04f)
            curveTo(2.34f, 8.36f, 0.0f, 10.91f, 0.0f, 14.0f)
            curveToRelative(0.0f, 3.31f, 2.69f, 6.0f, 6.0f, 6.0f)
            horizontalLineToRelative(13.0f)
            curveToRelative(2.76f, 0.0f, 5.0f, -2.24f, 5.0f, -5.0f)
            curveToRelative(0.0f, -2.64f, -2.05f, -4.78f, -4.65f, -4.96f)
            close()
            moveTo(19.0f, 18.0f)
            horizontalLineTo(6.0f)
            curveToRelative(-2.21f, 0.0f, -4.0f, -1.79f, -4.0f, -4.0f)
            curveToRelative(0.0f, -2.05f, 1.53f, -3.76f, 3.56f, -3.97f)
            lineToRelative(1.07f, -0.11f)
            lineToRelative(0.5f, -0.95f)
            curveTo(8.08f, 7.14f, 9.94f, 6.0f, 12.0f, 6.0f)
            curveToRelative(2.62f, 0.0f, 4.88f, 1.86f, 5.39f, 4.43f)
            lineToRelative(0.3f, 1.5f)
            lineToRelative(1.53f, 0.11f)
            curveToRelative(1.56f, 0.1f, 2.78f, 1.41f, 2.78f, 2.96f)
            curveToRelative(0.0f, 1.65f, -1.35f, 3.0f, -3.0f, 3.0f)
            close()
            moveTo(8.0f, 13.0f)
            horizontalLineToRelative(2.55f)
            verticalLineToRelative(3.0f)
            horizontalLineToRelative(2.9f)
            verticalLineToRelative(-3.0f)
            horizontalLineTo(16.0f)
            lineToRelative(-4.0f, -4.0f)
            close()
        }
    }

    val DeleteOutline: ImageVector by lazy {
        outlinedIcon("DeleteOutline") {
            moveTo(6.0f, 19.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(8.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            lineTo(18.0f, 7.0f)
            lineTo(6.0f, 7.0f)
            verticalLineToRelative(12.0f)
            close()
            moveTo(8.0f, 9.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(10.0f)
            lineTo(8.0f, 19.0f)
            lineTo(8.0f, 9.0f)
            close()
            moveTo(15.5f, 4.0f)
            lineToRelative(-1.0f, -1.0f)
            horizontalLineToRelative(-5.0f)
            lineToRelative(-1.0f, 1.0f)
            lineTo(5.0f, 4.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(14.0f)
            lineTo(19.0f, 4.0f)
            horizontalLineToRelative(-3.5f)
            close()
        }
    }

    val Download: ImageVector by lazy {
        outlinedIcon("Download") {
            moveTo(19.0f, 9.0f)
            horizontalLineToRelative(-4.0f)
            lineTo(15.0f, 3.0f)
            lineTo(9.0f, 3.0f)
            verticalLineToRelative(6.0f)
            lineTo(5.0f, 9.0f)
            lineToRelative(7.0f, 7.0f)
            lineToRelative(7.0f, -7.0f)
            close()
            moveTo(11.0f, 11.0f)
            lineTo(11.0f, 5.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(1.17f)
            lineTo(12.0f, 13.17f)
            lineTo(9.83f, 11.0f)
            lineTo(11.0f, 11.0f)
            close()
            moveTo(5.0f, 18.0f)
            horizontalLineToRelative(14.0f)
            verticalLineToRelative(2.0f)
            lineTo(5.0f, 20.0f)
            close()
        }
    }

    val DownloadDone: ImageVector by lazy {
        outlinedIcon("DownloadDone") {
            moveTo(5.0f, 18.0f)
            horizontalLineToRelative(14.0f)
            verticalLineToRelative(2.0f)
            lineTo(5.0f, 20.0f)
            verticalLineToRelative(-2.0f)
            close()
            moveTo(9.6f, 15.3f)
            lineTo(5.0f, 10.7f)
            lineToRelative(2.0f, -1.9f)
            lineToRelative(2.6f, 2.6f)
            lineTo(17.0f, 4.0f)
            lineToRelative(2.0f, 2.0f)
            lineToRelative(-9.4f, 9.3f)
            close()
        }
    }

    val GraphicEq: ImageVector by lazy {
        outlinedIcon("GraphicEq") {
            moveTo(7.0f, 18.0f)
            horizontalLineToRelative(2.0f)
            lineTo(9.0f, 6.0f)
            lineTo(7.0f, 6.0f)
            verticalLineToRelative(12.0f)
            close()
            moveTo(11.0f, 22.0f)
            horizontalLineToRelative(2.0f)
            lineTo(13.0f, 2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(20.0f)
            close()
            moveTo(3.0f, 14.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(-4.0f)
            lineTo(3.0f, 10.0f)
            verticalLineToRelative(4.0f)
            close()
            moveTo(15.0f, 18.0f)
            horizontalLineToRelative(2.0f)
            lineTo(17.0f, 6.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(12.0f)
            close()
            moveTo(19.0f, 10.0f)
            verticalLineToRelative(4.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(-4.0f)
            horizontalLineToRelative(-2.0f)
            close()
        }
    }

    val Pause: ImageVector by lazy {
        outlinedIcon("Pause") {
            moveTo(6.0f, 19.0f)
            horizontalLineToRelative(4.0f)
            lineTo(10.0f, 5.0f)
            lineTo(6.0f, 5.0f)
            verticalLineToRelative(14.0f)
            close()
            moveTo(14.0f, 5.0f)
            verticalLineToRelative(14.0f)
            horizontalLineToRelative(4.0f)
            lineTo(18.0f, 5.0f)
            horizontalLineToRelative(-4.0f)
            close()
        }
    }

    val Radio: ImageVector by lazy {
        outlinedIconWithPaths("Radio") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(20.0f, 6.0f)
                lineTo(8.3f, 6.0f)
                lineToRelative(8.26f, -3.34f)
                lineTo(15.88f, 1.0f)
                lineTo(3.24f, 6.15f)
                curveTo(2.51f, 6.43f, 2.0f, 7.17f, 2.0f, 8.0f)
                verticalLineToRelative(12.0f)
                curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
                horizontalLineToRelative(16.0f)
                curveToRelative(1.11f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                lineTo(22.0f, 8.0f)
                curveToRelative(0.0f, -1.11f, -0.89f, -2.0f, -2.0f, -2.0f)
                close()
                moveTo(20.0f, 8.0f)
                verticalLineToRelative(3.0f)
                horizontalLineToRelative(-2.0f)
                lineTo(18.0f, 9.0f)
                horizontalLineToRelative(-2.0f)
                verticalLineToRelative(2.0f)
                lineTo(4.0f, 11.0f)
                lineTo(4.0f, 8.0f)
                horizontalLineToRelative(16.0f)
                close()
                moveTo(4.0f, 20.0f)
                verticalLineToRelative(-7.0f)
                horizontalLineToRelative(16.0f)
                verticalLineToRelative(7.0f)
                lineTo(4.0f, 20.0f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(8.0f, 16.48f)
                moveToRelative(-2.5f, 0.0f)
                arcToRelative(2.5f, 2.5f, 0.0f, true, true, 5.0f, 0.0f)
                arcToRelative(2.5f, 2.5f, 0.0f, true, true, -5.0f, 0.0f)
            }
        }
    }

    val RssFeed: ImageVector by lazy {
        outlinedIconWithPaths("RssFeed") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6.18f, 17.82f)
                moveToRelative(-2.18f, 0.0f)
                arcToRelative(2.18f, 2.18f, 0.0f, true, true, 4.36f, 0.0f)
                arcToRelative(2.18f, 2.18f, 0.0f, true, true, -4.36f, 0.0f)
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(4.0f, 4.44f)
                verticalLineToRelative(2.83f)
                curveToRelative(7.03f, 0.0f, 12.73f, 5.7f, 12.73f, 12.73f)
                horizontalLineToRelative(2.83f)
                curveToRelative(0.0f, -8.59f, -6.97f, -15.56f, -15.56f, -15.56f)
                close()
                moveTo(4.0f, 10.1f)
                verticalLineToRelative(2.83f)
                curveToRelative(3.9f, 0.0f, 7.07f, 3.17f, 7.07f, 7.07f)
                horizontalLineToRelative(2.83f)
                curveToRelative(0.0f, -5.47f, -4.43f, -9.9f, -9.9f, -9.9f)
                close()
            }
        }
    }

    val StarBorder: ImageVector by lazy {
        outlinedIcon("StarBorder") {
            moveTo(22.0f, 9.24f)
            lineToRelative(-7.19f, -0.62f)
            lineTo(12.0f, 2.0f)
            lineTo(9.19f, 8.63f)
            lineTo(2.0f, 9.24f)
            lineToRelative(5.46f, 4.73f)
            lineTo(5.82f, 21.0f)
            lineTo(12.0f, 17.27f)
            lineTo(18.18f, 21.0f)
            lineToRelative(-1.63f, -7.03f)
            lineTo(22.0f, 9.24f)
            close()
            moveTo(12.0f, 15.4f)
            lineToRelative(-3.76f, 2.27f)
            lineToRelative(1.0f, -4.28f)
            lineToRelative(-3.32f, -2.88f)
            lineToRelative(4.38f, -0.38f)
            lineTo(12.0f, 6.1f)
            lineToRelative(1.71f, 4.04f)
            lineToRelative(4.38f, 0.38f)
            lineToRelative(-3.32f, 2.88f)
            lineToRelative(1.0f, 4.28f)
            lineTo(12.0f, 15.4f)
            close()
        }
    }

    val Tune: ImageVector by lazy {
        outlinedIcon("Tune") {
            moveTo(3.0f, 17.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(6.0f)
            verticalLineToRelative(-2.0f)
            lineTo(3.0f, 17.0f)
            close()
            moveTo(3.0f, 5.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(10.0f)
            lineTo(13.0f, 5.0f)
            lineTo(3.0f, 5.0f)
            close()
            moveTo(13.0f, 21.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-8.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(2.0f)
            close()
            moveTo(7.0f, 9.0f)
            verticalLineToRelative(2.0f)
            lineTo(3.0f, 11.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(2.0f)
            lineTo(9.0f, 9.0f)
            lineTo(7.0f, 9.0f)
            close()
            moveTo(21.0f, 13.0f)
            verticalLineToRelative(-2.0f)
            lineTo(11.0f, 11.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(10.0f)
            close()
            moveTo(15.0f, 9.0f)
            horizontalLineToRelative(2.0f)
            lineTo(17.0f, 7.0f)
            horizontalLineToRelative(4.0f)
            lineTo(21.0f, 5.0f)
            horizontalLineToRelative(-4.0f)
            lineTo(17.0f, 3.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(6.0f)
            close()
        }
    }

    val Upload: ImageVector by lazy {
        outlinedIcon("Upload") {
            moveTo(9.0f, 16.0f)
            horizontalLineToRelative(6.0f)
            verticalLineToRelative(-6.0f)
            horizontalLineToRelative(4.0f)
            lineToRelative(-7.0f, -7.0f)
            lineToRelative(-7.0f, 7.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(6.0f)
            close()
            moveTo(12.0f, 5.83f)
            lineTo(14.17f, 8.0f)
            lineTo(13.0f, 8.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(-2.0f)
            lineTo(11.0f, 8.0f)
            lineTo(9.83f, 8.0f)
            lineTo(12.0f, 5.83f)
            close()
            moveTo(5.0f, 18.0f)
            horizontalLineToRelative(14.0f)
            verticalLineToRelative(2.0f)
            lineTo(5.0f, 20.0f)
            close()
        }
    }

    private inline fun outlinedIcon(
        name: String,
        crossinline pathBlock: PathBuilder.() -> Unit,
    ): ImageVector = outlinedIconWithPaths(name) {
        path(fill = SolidColor(Color.Black)) { pathBlock() }
    }

    private inline fun outlinedIconWithPaths(
        name: String,
        crossinline builderBlock: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply { builderBlock() }.build()
}
