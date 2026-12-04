package io.github.kerneldroid.hyperflow.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Material Symbols Rounded (24dp) icon vectors for HyperFlow UI.
 */
object HyperFlowIcons {

    val ArrowBackRounded: ImageVector by lazy {
        icon("ArrowBackRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(19f, 12f)
                horizontalLineTo(5f)
                moveTo(11f, 6f)
                lineTo(5f, 12f)
                lineTo(11f, 18f)
            }
        }
    }

    val SearchRounded: ImageVector by lazy {
        icon("SearchRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.95f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(10.8f, 17.6f)
                arcTo(6.8f, 6.8f, 0f, true, false, 10.8f, 4f)
                arcTo(6.8f, 6.8f, 0f, true, false, 10.8f, 17.6f)
                close()
                moveTo(15.8f, 15.8f)
                lineTo(20f, 20f)
            }
        }
    }

    val LanguageRounded: ImageVector by lazy {
        icon("LanguageRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 21f)
                arcTo(9f, 9f, 0f, true, false, 12f, 3f)
                arcTo(9f, 9f, 0f, true, false, 12f, 21f)
                close()
                moveTo(3.6f, 9f)
                horizontalLineTo(20.4f)
                moveTo(3.6f, 15f)
                horizontalLineTo(20.4f)
                moveTo(12f, 3f)
                curveTo(14.5f, 5.6f, 15.8f, 8.7f, 15.8f, 12f)
                curveTo(15.8f, 15.3f, 14.5f, 18.4f, 12f, 21f)
                curveTo(9.5f, 18.4f, 8.2f, 15.3f, 8.2f, 12f)
                curveTo(8.2f, 8.7f, 9.5f, 5.6f, 12f, 3f)
            }
        }
    }

    val HomeRounded: ImageVector by lazy {
        icon("HomeRounded") {
            path(fill = SolidColor(Color.Black), pathFillType = PathFillType.NonZero) {
                moveTo(6f, 19f)
                horizontalLineTo(9f)
                verticalLineTo(14f)
                curveTo(9f, 13.45f, 9.45f, 13f, 10f, 13f)
                horizontalLineTo(14f)
                curveTo(14.55f, 13f, 15f, 13.45f, 15f, 14f)
                verticalLineTo(19f)
                horizontalLineTo(18f)
                verticalLineTo(10f)
                lineTo(12f, 5.5f)
                lineTo(6f, 10f)
                verticalLineTo(19f)
                close()
                moveTo(4f, 19f)
                verticalLineTo(10f)
                curveTo(4f, 9.37f, 4.29f, 8.78f, 4.8f, 8.4f)
                lineTo(10.8f, 3.9f)
                curveTo(11.51f, 3.37f, 12.49f, 3.37f, 13.2f, 3.9f)
                lineTo(19.2f, 8.4f)
                curveTo(19.71f, 8.78f, 20f, 9.37f, 20f, 10f)
                verticalLineTo(19f)
                curveTo(20f, 20.1f, 19.1f, 21f, 18f, 21f)
                horizontalLineTo(14f)
                curveTo(13.45f, 21f, 13f, 20.55f, 13f, 20f)
                verticalLineTo(15f)
                horizontalLineTo(11f)
                verticalLineTo(20f)
                curveTo(11f, 20.55f, 10.55f, 21f, 10f, 21f)
                horizontalLineTo(6f)
                curveTo(4.9f, 21f, 4f, 20.1f, 4f, 19f)
                close()
            }
        }
    }

    val SettingsRounded: ImageVector by lazy {
        icon("SettingsRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 15f)
                curveTo(13.66f, 15f, 15f, 13.66f, 15f, 12f)
                curveTo(15f, 10.34f, 13.66f, 9f, 12f, 9f)
                curveTo(10.34f, 9f, 9f, 10.34f, 9f, 12f)
                curveTo(9f, 13.66f, 10.34f, 15f, 12f, 15f)
                close()
                moveTo(19.4f, 15f)
                arcTo(1.65f, 1.65f, 0f, false, false, 19.73f, 16.82f)
                lineTo(19.79f, 16.88f)
                arcTo(2f, 2f, 0f, false, true, 16.96f, 19.71f)
                lineTo(16.9f, 19.65f)
                arcTo(1.65f, 1.65f, 0f, false, false, 15.08f, 19.32f)
                arcTo(1.65f, 1.65f, 0f, false, false, 14.08f, 20.83f)
                verticalLineTo(21f)
                arcTo(2f, 2f, 0f, false, true, 10.08f, 21f)
                verticalLineTo(20.91f)
                arcTo(1.65f, 1.65f, 0f, false, false, 9f, 19.4f)
                arcTo(1.65f, 1.65f, 0f, false, false, 7.18f, 19.73f)
                lineTo(7.12f, 19.79f)
                arcTo(2f, 2f, 0f, false, true, 4.29f, 16.96f)
                lineTo(4.35f, 16.9f)
                arcTo(1.65f, 1.65f, 0f, false, false, 4.68f, 15.08f)
                arcTo(1.65f, 1.65f, 0f, false, false, 3.17f, 14.08f)
                horizontalLineTo(3f)
                arcTo(2f, 2f, 0f, false, true, 3f, 10.08f)
                horizontalLineTo(3.09f)
                arcTo(1.65f, 1.65f, 0f, false, false, 4.6f, 9f)
                arcTo(1.65f, 1.65f, 0f, false, false, 4.27f, 7.18f)
                lineTo(4.21f, 7.12f)
                arcTo(2f, 2f, 0f, false, true, 7.04f, 4.29f)
                lineTo(7.1f, 4.35f)
                arcTo(1.65f, 1.65f, 0f, false, false, 8.92f, 4.68f)
                horizontalLineTo(9f)
                arcTo(1.65f, 1.65f, 0f, false, false, 10f, 3.17f)
                verticalLineTo(3f)
                arcTo(2f, 2f, 0f, false, true, 14f, 3f)
                verticalLineTo(3.09f)
                arcTo(1.65f, 1.65f, 0f, false, false, 15f, 4.6f)
                arcTo(1.65f, 1.65f, 0f, false, false, 16.82f, 4.27f)
                lineTo(16.88f, 4.21f)
                arcTo(2f, 2f, 0f, false, true, 19.71f, 7.04f)
                lineTo(19.65f, 7.1f)
                arcTo(1.65f, 1.65f, 0f, false, false, 19.32f, 8.92f)
                verticalLineTo(9f)
                arcTo(1.65f, 1.65f, 0f, false, false, 20.83f, 10f)
                horizontalLineTo(21f)
                arcTo(2f, 2f, 0f, false, true, 21f, 14f)
                horizontalLineTo(20.91f)
                arcTo(1.65f, 1.65f, 0f, false, false, 19.4f, 15f)
                close()
            }
        }
    }

    val AppsRounded: ImageVector by lazy {
        icon("AppsRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 6f)
                arcTo(2f, 2f, 0f, false, true, 6f, 4f)
                horizontalLineTo(9f)
                arcTo(2f, 2f, 0f, false, true, 11f, 6f)
                verticalLineTo(9f)
                arcTo(2f, 2f, 0f, false, true, 9f, 11f)
                horizontalLineTo(6f)
                arcTo(2f, 2f, 0f, false, true, 4f, 9f)
                close()
                moveTo(13f, 6f)
                arcTo(2f, 2f, 0f, false, true, 15f, 4f)
                horizontalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 20f, 6f)
                verticalLineTo(9f)
                arcTo(2f, 2f, 0f, false, true, 18f, 11f)
                horizontalLineTo(15f)
                arcTo(2f, 2f, 0f, false, true, 13f, 9f)
                close()
                moveTo(4f, 15f)
                arcTo(2f, 2f, 0f, false, true, 6f, 13f)
                horizontalLineTo(9f)
                arcTo(2f, 2f, 0f, false, true, 11f, 15f)
                verticalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 9f, 20f)
                horizontalLineTo(6f)
                arcTo(2f, 2f, 0f, false, true, 4f, 18f)
                close()
                moveTo(13f, 15f)
                arcTo(2f, 2f, 0f, false, true, 15f, 13f)
                horizontalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 20f, 15f)
                verticalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 18f, 20f)
                horizontalLineTo(15f)
                arcTo(2f, 2f, 0f, false, true, 13f, 18f)
                close()
            }
        }
    }

    val SwipeUpRounded: ImageVector by lazy {
        icon("SwipeUpRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6f, 19f)
                horizontalLineTo(18f)
                moveTo(12f, 14.5f)
                verticalLineTo(5.5f)
                moveTo(7.5f, 10f)
                lineTo(12f, 5.5f)
                lineTo(16.5f, 10f)
            }
        }
    }

    val AccessibilityRounded: ImageVector by lazy {
        icon("AccessibilityRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 6.2f)
                arcTo(1.7f, 1.7f, 0f, true, false, 12f, 2.8f)
                arcTo(1.7f, 1.7f, 0f, true, false, 12f, 6.2f)
                close()
                moveTo(5f, 9f)
                horizontalLineTo(19f)
                moveTo(12f, 9f)
                verticalLineTo(14f)
                moveTo(12f, 14f)
                lineTo(8.5f, 20.5f)
                moveTo(12f, 14f)
                lineTo(15.5f, 20.5f)
            }
        }
    }

    val ShieldRounded: ImageVector by lazy {
        icon("ShieldRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f)
                lineTo(19f, 6f)
                verticalLineTo(11.5f)
                curveTo(19f, 16.2f, 16f, 19.6f, 12f, 21f)
                curveTo(8f, 19.6f, 5f, 16.2f, 5f, 11.5f)
                verticalLineTo(6f)
                close()
            }
        }
    }

    val BatteryRounded: ImageVector by lazy {
        icon("BatteryRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(9f, 4f)
                horizontalLineTo(15f)
                moveTo(7f, 7f)
                horizontalLineTo(17f)
                arcTo(1.5f, 1.5f, 0f, false, true, 18.5f, 8.5f)
                verticalLineTo(19.5f)
                arcTo(1.5f, 1.5f, 0f, false, true, 17f, 21f)
                horizontalLineTo(7f)
                arcTo(1.5f, 1.5f, 0f, false, true, 5.5f, 19.5f)
                verticalLineTo(8.5f)
                arcTo(1.5f, 1.5f, 0f, false, true, 7f, 7f)
                close()
                moveTo(12.5f, 10.5f)
                lineTo(10f, 14.2f)
                horizontalLineTo(12f)
                lineTo(11.5f, 17.5f)
                lineTo(14f, 13.8f)
                horizontalLineTo(12f)
                close()
            }
        }
    }

    val BoltRounded: ImageVector by lazy {
        icon("BoltRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13.2f, 3f)
                lineTo(6f, 13.2f)
                horizontalLineTo(11.5f)
                lineTo(10.8f, 21f)
                lineTo(18f, 10.8f)
                horizontalLineTo(12.5f)
                close()
            }
        }
    }

    val TerminalRounded: ImageVector by lazy {
        icon("TerminalRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 6f)
                arcTo(2f, 2f, 0f, false, true, 6f, 4f)
                horizontalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 20f, 6f)
                verticalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 18f, 20f)
                horizontalLineTo(6f)
                arcTo(2f, 2f, 0f, false, true, 4f, 18f)
                close()
                moveTo(8f, 10f)
                lineTo(10.8f, 12.5f)
                lineTo(8f, 15f)
                moveTo(13f, 15f)
                horizontalLineTo(16.5f)
            }
        }
    }

    val KeyRounded: ImageVector by lazy {
        icon("KeyRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8f, 15f)
                arcTo(3.5f, 3.5f, 0f, true, false, 8f, 8f)
                arcTo(3.5f, 3.5f, 0f, true, false, 8f, 15f)
                close()
                moveTo(11.5f, 11.5f)
                horizontalLineTo(20f)
                moveTo(17f, 11.5f)
                verticalLineTo(15f)
                moveTo(20f, 11.5f)
                verticalLineTo(14f)
            }
        }
    }

    val PaletteRounded: ImageVector by lazy {
        icon("PaletteRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f)
                curveTo(7.03f, 3f, 3f, 7.03f, 3f, 12f)
                curveTo(3f, 16.97f, 7.03f, 21f, 12f, 21f)
                curveTo(13.1f, 21f, 14f, 20.1f, 14f, 19f)
                curveTo(14f, 18.47f, 13.79f, 17.99f, 13.46f, 17.63f)
                curveTo(13.14f, 17.28f, 12.95f, 16.82f, 12.95f, 16.3f)
                curveTo(12.95f, 15.2f, 13.85f, 14.3f, 14.95f, 14.3f)
                horizontalLineTo(17f)
                curveTo(19.21f, 14.3f, 21f, 12.51f, 21f, 10.3f)
                curveTo(21f, 6.27f, 16.97f, 3f, 12f, 3f)
                close()
            }
        }
    }

    val KeyboardRounded: ImageVector by lazy {
        icon("KeyboardRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.5f, 7f)
                arcTo(2f, 2f, 0f, false, true, 5.5f, 5f)
                horizontalLineTo(18.5f)
                arcTo(2f, 2f, 0f, false, true, 20.5f, 7f)
                verticalLineTo(17f)
                arcTo(2f, 2f, 0f, false, true, 18.5f, 19f)
                horizontalLineTo(5.5f)
                arcTo(2f, 2f, 0f, false, true, 3.5f, 17f)
                close()
                moveTo(8f, 15f)
                horizontalLineTo(16f)
                moveTo(7.5f, 9.5f)
                horizontalLineTo(8.5f)
                moveTo(11.5f, 9.5f)
                horizontalLineTo(12.5f)
                moveTo(15.5f, 9.5f)
                horizontalLineTo(16.5f)
            }
        }
    }

    val AssistantRounded: ImageVector by lazy {
        icon("AssistantRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f)
                curveTo(12.6f, 8.2f, 15.8f, 11.4f, 21f, 12f)
                curveTo(15.8f, 12.6f, 12.6f, 15.8f, 12f, 21f)
                curveTo(11.4f, 15.8f, 8.2f, 12.6f, 3f, 12f)
                curveTo(8.2f, 11.4f, 11.4f, 8.2f, 12f, 3f)
                close()
            }
        }
    }

    val NavigationBarRounded: ImageVector by lazy {
        icon("NavigationBarRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(5f, 4f)
                horizontalLineTo(19f)
                arcTo(2f, 2f, 0f, false, true, 21f, 6f)
                verticalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 19f, 20f)
                horizontalLineTo(5f)
                arcTo(2f, 2f, 0f, false, true, 3f, 18f)
                verticalLineTo(6f)
                arcTo(2f, 2f, 0f, false, true, 5f, 4f)
                close()
                moveTo(8.5f, 16.5f)
                horizontalLineTo(15.5f)
            }
        }
    }

    val TuneRounded: ImageVector by lazy {
        icon("TuneRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 7f)
                horizontalLineTo(10f)
                moveTo(14f, 7f)
                horizontalLineTo(20f)
                moveTo(12f, 9.2f)
                arcTo(2.2f, 2.2f, 0f, true, false, 12f, 4.8f)
                arcTo(2.2f, 2.2f, 0f, true, false, 12f, 9.2f)
                close()
                moveTo(4f, 17f)
                horizontalLineTo(14f)
                moveTo(18f, 17f)
                horizontalLineTo(20f)
                moveTo(16f, 19.2f)
                arcTo(2.2f, 2.2f, 0f, true, false, 16f, 14.8f)
                arcTo(2.2f, 2.2f, 0f, true, false, 16f, 19.2f)
                close()
            }
        }
    }

    val InfoRounded: ImageVector by lazy {
        icon("InfoRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 21f)
                arcTo(9f, 9f, 0f, true, false, 12f, 3f)
                arcTo(9f, 9f, 0f, true, false, 12f, 21f)
                close()
                moveTo(12f, 11.2f)
                verticalLineTo(16f)
                moveTo(12f, 8f)
                horizontalLineTo(12.01f)
            }
        }
    }

    val AnimationRounded: ImageVector by lazy {
        icon("AnimationRounded") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // Layered motion circles representing smooth window transitions
                moveTo(15.5f, 19f)
                arcTo(5.5f, 5.5f, 0f, true, false, 15.5f, 8f)
                arcTo(5.5f, 5.5f, 0f, true, false, 15.5f, 19f)
                close()
                moveTo(8.5f, 15.5f)
                arcTo(4.2f, 4.2f, 0f, false, true, 8.5f, 7.1f)
                moveTo(5.2f, 13.5f)
                arcTo(3.2f, 3.2f, 0f, false, true, 5.2f, 7.1f)
            }
        }
    }

    private inline fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply(block).build()
    }
}
