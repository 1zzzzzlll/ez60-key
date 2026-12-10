package net.neet.zoom.wear.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

private val Ink = SolidColor(Color.White)

private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = "MingCute.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

// 除尾门外都是 MingCute 图标（Apache-2.0，见 wear/third_party/MingCute-LICENSE.txt）的副本，
// 名字注在各自上方；尾门是本项目按同样规格自绘的。
object WatchIcons {
    /** `mingcute:car-line` */
    val Car: ImageVector = icon("car-line") {
        path(fill = Ink) {
            moveTo(8f, 14.5f)
            arcToRelative(0.5f, 0.5f, 0f, true, true, -1f, 0f)
            arcToRelative(0.5f, 0.5f, 0f, false, true, 1f, 0f)
            moveToRelative(9f, 0f)
            arcToRelative(0.5f, 0.5f, 0f, true, true, -1f, 0f)
            arcToRelative(0.5f, 0.5f, 0f, false, true, 1f, 0f)
        }
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(3f, 9f)
            reflectiveCurveToRelative(4f, 2f, 9f, 2f)
            reflectiveCurveToRelative(9f, -2f, 9f, -2f)
            moveTo(8f, 14.5f)
            arcToRelative(0.5f, 0.5f, 0f, true, true, -1f, 0f)
            arcToRelative(0.5f, 0.5f, 0f, false, true, 1f, 0f)
            close()
            moveToRelative(9f, 0f)
            arcToRelative(0.5f, 0.5f, 0f, true, true, -1f, 0f)
            arcToRelative(0.5f, 0.5f, 0f, false, true, 1f, 0f)
            close()
            moveToRelative(3f, 4f)
            verticalLineToRelative(1f)
            arcToRelative(0.5f, 0.5f, 0f, false, true, -1f, 0f)
            verticalLineToRelative(-1f)
            arcToRelative(0.5f, 0.5f, 0f, false, true, 1f, 0f)
            close()
            moveToRelative(-15f, 0f)
            verticalLineToRelative(1f)
            arcToRelative(0.5f, 0.5f, 0f, false, true, -1f, 0f)
            verticalLineToRelative(-1f)
            arcToRelative(0.5f, 0.5f, 0f, false, true, 1f, 0f)
            close()
            moveToRelative(-2f, -5.028f)
            verticalLineTo(16f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(14f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineToRelative(-2.528f)
            arcToRelative(2f, 2f, 0f, false, false, -0.211f, -0.894f)
            lineToRelative(-3.236f, -6.472f)
            arcTo(2f, 2f, 0f, false, false, 15.763f, 5f)
            horizontalLineTo(8.237f)
            arcToRelative(2f, 2f, 0f, false, false, -1.789f, 1.106f)
            lineToRelative(-3.236f, 6.472f)
            arcToRelative(2f, 2f, 0f, false, false, -0.211f, 0.894f)
            close()
        }
    }

    /** `mingcute:lock-line` */
    val Lock: ImageVector = icon("lock-line") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(12f, 15f)
            verticalLineToRelative(2f)
            moveToRelative(0f, -2f)
            arcToRelative(1f, 1f, 0f, true, false, 0f, -2f)
            arcToRelative(1f, 1f, 0f, false, false, 0f, 2f)
            close()
            moveToRelative(5f, -6f)
            verticalLineTo(8f)
            arcTo(5f, 5f, 0f, false, false, 7f, 8f)
            verticalLineToRelative(1f)
            close()
            moveTo(5f, 21f)
            horizontalLineToRelative(14f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, -1f)
            verticalLineTo(10f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, -1f)
            horizontalLineTo(5f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, 1f)
            verticalLineToRelative(10f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, 1f)
            close()
        }
    }

    /** `mingcute:unlock-line` */
    val Unlock: ImageVector = icon("unlock-line") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(12f, 15f)
            verticalLineToRelative(2f)
            moveToRelative(0f, -2f)
            arcToRelative(1f, 1f, 0f, true, false, 0f, -2f)
            arcToRelative(1f, 1f, 0f, false, false, 0f, 2f)
            close()
            moveTo(7f, 9f)
            verticalLineTo(8f)
            arcToRelative(5f, 5f, 0f, false, true, 7.5f, -4.33f)
            moveToRelative(3.875f, -0.615f)
            lineToRelative(-0.13f, 0.483f)
            moveToRelative(1.414f, 2.448f)
            lineToRelative(0.966f, 0.26f)
            moveTo(5f, 21f)
            horizontalLineToRelative(14f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, -1f)
            verticalLineTo(10f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, -1f)
            horizontalLineTo(5f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, 1f)
            verticalLineToRelative(10f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, 1f)
            close()
        }
    }

    /** `zoom:trunk` */
    val Trunk: ImageVector = icon("zoom:trunk") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(8.5f, 7.5f)
            horizontalLineToRelative(4.4f)
            arcToRelative(2f, 2f, 0f, false, true, 1.6f, 0.8f)
            lineToRelative(2.5f, 3.2f)
            horizontalLineToRelative(1.8f)
            arcToRelative(2.2f, 2.2f, 0f, false, true, 2.2f, 2.2f)
            verticalLineToRelative(2.3f)
            arcToRelative(1f, 1f, 0f, false, true, -1f, 1f)
            horizontalLineToRelative(-1f)
            moveTo(14f, 17f)
            horizontalLineToRelative(-4f)
            moveTo(5f, 17f)
            horizontalLineToRelative(-0.8f)
            arcToRelative(1.2f, 1.2f, 0f, false, true, -1.2f, -1.2f)
            verticalLineToRelative(-2.8f)
            arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, -1.5f)
            horizontalLineToRelative(0.6f)
            moveTo(8.5f, 7.5f)
            lineTo(5.2f, 3.6f)
            moveTo(10.5f, 11.5f)
            horizontalLineToRelative(6f)
        }
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(5.5f, 17f)
            arcToRelative(2f, 2f, 0f, true, false, 4f, 0f)
            arcToRelative(2f, 2f, 0f, true, false, -4f, 0f)
            close()
        }
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(14.5f, 17f)
            arcToRelative(2f, 2f, 0f, true, false, 4f, 0f)
            arcToRelative(2f, 2f, 0f, true, false, -4f, 0f)
            close()
        }
    }

    /** `mingcute:horn-2-line` */
    val Find: ImageVector = icon("horn-2-line") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round) {
            moveToRelative(9f, 15f)
            lineToRelative(-0.572f, 1.334f)
            arcToRelative(1f, 1f, 0f, false, false, 0.603f, 1.343f)
            lineToRelative(5.096f, 1.699f)
            arcToRelative(1f, 1f, 0f, false, false, 1.236f, -0.555f)
            lineTo(16f, 17.333f)
            moveTo(7f, 9.01f)
            verticalLineToRelative(4.98f)
            moveToRelative(13f, -2.49f)
            curveToRelative(0f, -2.87f, -0.407f, -4.722f, -0.701f, -5.688f)
            curveToRelative(-0.145f, -0.476f, -0.65f, -0.695f, -1.122f, -0.538f)
            lineToRelative(-10.86f, 3.62f)
            arcToRelative(1f, 1f, 0f, false, true, -0.633f, 0f)
            lineTo(5.316f, 8.44f)
            arcTo(1f, 1f, 0f, false, false, 4f, 9.387f)
            verticalLineToRelative(4.226f)
            arcToRelative(1f, 1f, 0f, false, false, 1.316f, 0.948f)
            lineToRelative(1.368f, -0.456f)
            arcToRelative(1f, 1f, 0f, false, true, 0.632f, 0f)
            lineToRelative(10.861f, 3.62f)
            curveToRelative(0.472f, 0.158f, 0.977f, -0.06f, 1.122f, -0.537f)
            curveToRelative(0.294f, -0.966f, 0.701f, -2.819f, 0.701f, -5.688f)
            close()
        }
    }

    /** `mingcute:wind-line` */
    val Air: ImageVector = icon("wind-line") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(3f, 12f)
            horizontalLineToRelative(15.5f)
            arcToRelative(2.5f, 2.5f, 0f, true, false, -2.45f, -3f)
            moveTo(5f, 8f)
            horizontalLineToRelative(5.5f)
            arcToRelative(2.5f, 2.5f, 0f, true, false, -2.45f, -3f)
            moveTo(8f, 16f)
            horizontalLineToRelative(6.5f)
            arcToRelative(2.5f, 2.5f, 0f, true, true, -2.45f, 3f)
        }
    }

    /** `mingcute:shield-line` */
    val Shield: ImageVector = icon("shield-line") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(9f, 12f)
            horizontalLineToRelative(6f)
            moveToRelative(-3f, 3f)
            verticalLineTo(9f)
            moveTo(8.422f, 19.211f)
            lineToRelative(3.354f, 1.677f)
            arcToRelative(0.5f, 0.5f, 0f, false, false, 0.448f, 0f)
            lineToRelative(3.354f, -1.677f)
            arcTo(8f, 8f, 0f, false, false, 20f, 12.056f)
            verticalLineTo(6.693f)
            arcToRelative(1f, 1f, 0f, false, false, -0.649f, -0.936f)
            lineToRelative(-7f, -2.625f)
            arcToRelative(1f, 1f, 0f, false, false, -0.702f, 0f)
            lineToRelative(-7f, 2.625f)
            arcTo(1f, 1f, 0f, false, false, 4f, 6.693f)
            verticalLineToRelative(5.363f)
            arcToRelative(8f, 8f, 0f, false, false, 4.422f, 7.155f)
            close()
        }
    }

    /** `mingcute:settings-3-line` */
    val Gear: ImageVector = icon("settings-3-line") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round) {
            moveTo(17.947f, 5.545f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, -0.171f, -0.447f)
            arcToRelative(9f, 9f, 0f, false, false, -2.684f, -1.551f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, -0.473f, 0.075f)
            curveToRelative(-0.761f, 0.548f, -1.658f, 0.88f, -2.619f, 0.88f)
            curveToRelative(-0.96f, 0f, -1.858f, -0.332f, -2.62f, -0.88f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, -0.473f, -0.075f)
            arcToRelative(9f, 9f, 0f, false, false, -2.683f, 1.552f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, -0.171f, 0.446f)
            curveToRelative(0.093f, 0.933f, -0.068f, 1.875f, -0.548f, 2.706f)
            curveToRelative(-0.48f, 0.832f, -1.215f, 1.443f, -2.07f, 1.828f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, -0.302f, 0.373f)
            arcToRelative(9f, 9f, 0f, false, false, 0f, 3.098f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, 0.301f, 0.373f)
            curveToRelative(0.856f, 0.386f, 1.59f, 0.997f, 2.07f, 1.828f)
            reflectiveCurveToRelative(0.642f, 1.773f, 0.549f, 2.706f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, 0.171f, 0.447f)
            arcToRelative(9f, 9f, 0f, false, false, 2.683f, 1.552f)
            curveToRelative(0.16f, 0.058f, 0.336f, 0.024f, 0.474f, -0.075f)
            curveToRelative(0.761f, -0.549f, 1.659f, -0.88f, 2.619f, -0.88f)
            reflectiveCurveToRelative(1.858f, 0.331f, 2.62f, 0.88f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, 0.473f, 0.075f)
            arcToRelative(9f, 9f, 0f, false, false, 2.683f, -1.552f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, 0.171f, -0.447f)
            curveToRelative(-0.093f, -0.933f, 0.068f, -1.875f, 0.548f, -2.706f)
            reflectiveCurveToRelative(1.215f, -1.442f, 2.07f, -1.828f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, 0.302f, -0.373f)
            arcToRelative(9f, 9f, 0f, false, false, 0f, -3.098f)
            arcToRelative(0.51f, 0.51f, 0f, false, false, -0.301f, -0.373f)
            curveToRelative(-0.856f, -0.385f, -1.59f, -0.996f, -2.07f, -1.828f)
            curveToRelative(-0.48f, -0.83f, -0.642f, -1.773f, -0.549f, -2.706f)
            close()
        }
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round) {
            moveTo(15f, 12f)
            arcToRelative(3f, 3f, 0f, true, true, -6f, 0f)
            arcToRelative(3f, 3f, 0f, false, true, 6f, 0f)
            close()
        }
    }

    /** `mingcute:add-line` */
    val Plus: ImageVector = icon("add-line") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(5f, 12f)
            horizontalLineToRelative(14f)
            moveToRelative(-7f, 7f)
            verticalLineTo(5f)
        }
    }

    /** `mingcute:minimize-line` */
    val Minus: ImageVector = icon("minimize-line") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(5f, 12f)
            horizontalLineToRelative(14f)
        }
    }

    /** `mingcute:refresh-2-line` */
    val Sync: ImageVector = icon("refresh-2-line") {
        path(stroke = Ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(3.811f, 8.264f)
            arcTo(9f, 9f, 0f, false, true, 14.33f, 3.307f)
            arcToRelative(9f, 9f, 0f, false, true, 6.672f, 8.622f)
            curveToRelative(0f, 0.08f, -0.088f, 0.126f, -0.154f, 0.082f)
            lineToRelative(-2.678f, -1.804f)
            curveToRelative(-0.091f, -0.062f, -0.03f, -0.205f, 0.078f, -0.181f)
            lineTo(20f, 10.41f)
            moveToRelative(0.189f, 5.327f)
            curveToRelative(-1.789f, 3.932f, -6.208f, 6.112f, -10.519f, 4.956f)
            arcToRelative(9f, 9f, 0f, false, true, -6.672f, -8.622f)
            curveToRelative(0f, -0.08f, 0.088f, -0.126f, 0.154f, -0.082f)
            lineToRelative(2.678f, 1.805f)
            curveToRelative(0.091f, 0.061f, 0.03f, 0.204f, -0.078f, 0.18f)
            lineTo(4f, 13.59f)
        }
    }
}
