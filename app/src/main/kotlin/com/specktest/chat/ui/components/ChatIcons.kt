package com.specktest.chat.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object ChatIcons {
    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun ImageVector.Builder.stroke(width: Float = 2f, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    val Menu: ImageVector = icon("Menu") {
        stroke {
            moveTo(4f, 7f); lineTo(20f, 7f)
            moveTo(4f, 12f); lineTo(14f, 12f)
            moveTo(4f, 17f); lineTo(20f, 17f)
        }
    }

    val Plus: ImageVector = icon("Plus") {
        stroke(2.4f) {
            moveTo(12f, 5f); lineTo(12f, 19f)
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    val Send: ImageVector = icon("Send") {
        stroke(2.4f) {
            moveTo(12f, 19f); lineTo(12f, 6f)
            moveTo(6f, 11.5f); lineTo(12f, 5.5f); lineTo(18f, 11.5f)
        }
    }

    val Stop: ImageVector = icon("Stop") {
        path(fill = SolidColor(Color.Black)) {
            moveTo(9f, 6.5f)
            lineTo(15f, 6.5f)
            arcTo(2.5f, 2.5f, 0f, false, true, 17.5f, 9f)
            lineTo(17.5f, 15f)
            arcTo(2.5f, 2.5f, 0f, false, true, 15f, 17.5f)
            lineTo(9f, 17.5f)
            arcTo(2.5f, 2.5f, 0f, false, true, 6.5f, 15f)
            lineTo(6.5f, 9f)
            arcTo(2.5f, 2.5f, 0f, false, true, 9f, 6.5f)
            close()
        }
    }

    val Close: ImageVector = icon("Close") {
        stroke {
            moveTo(6f, 6f); lineTo(18f, 18f)
            moveTo(18f, 6f); lineTo(6f, 18f)
        }
    }

    val Spark: ImageVector = icon("Spark") {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 3f)
            lineTo(13.9f, 8.1f)
            lineTo(19f, 10f)
            lineTo(13.9f, 11.9f)
            lineTo(12f, 17f)
            lineTo(10.1f, 11.9f)
            lineTo(5f, 10f)
            lineTo(10.1f, 8.1f)
            close()
            moveTo(18.5f, 15f)
            lineTo(19.3f, 17.2f)
            lineTo(21.5f, 18f)
            lineTo(19.3f, 18.8f)
            lineTo(18.5f, 21f)
            lineTo(17.7f, 18.8f)
            lineTo(15.5f, 18f)
            lineTo(17.7f, 17.2f)
            close()
        }
    }

    val Search: ImageVector = icon("Search") {
        stroke(2f) {
            moveTo(11f, 4.5f)
            curveTo(7.4f, 4.5f, 4.5f, 7.4f, 4.5f, 11f)
            curveTo(4.5f, 14.6f, 7.4f, 17.5f, 11f, 17.5f)
            curveTo(14.6f, 17.5f, 17.5f, 14.6f, 17.5f, 11f)
            curveTo(17.5f, 7.4f, 14.6f, 4.5f, 11f, 4.5f)
            close()
            moveTo(16.2f, 16.2f); lineTo(20f, 20f)
        }
    }

    val ArrowUpRight: ImageVector = icon("ArrowUpRight") {
        stroke {
            moveTo(7f, 17f); lineTo(17f, 7f)
            moveTo(9f, 7f); lineTo(17f, 7f); lineTo(17f, 15f)
        }
    }

    val Check: ImageVector = icon("Check") {
        stroke(2.4f) {
            moveTo(5f, 12.5f)
            lineTo(9.2f, 16.7f)
            lineTo(19f, 7f)
        }
    }

    val ChevronDown: ImageVector = icon("ChevronDown") {
        stroke(2f) {
            moveTo(6f, 9f)
            lineTo(12f, 15f)
            lineTo(18f, 9f)
        }
    }

    val Calculator: ImageVector = icon("Calculator") {
        stroke(1.8f) {
            moveTo(7f, 4.5f)
            lineTo(17f, 4.5f)
            arcTo(2.5f, 2.5f, 0f, false, true, 19.5f, 7f)
            lineTo(19.5f, 17f)
            arcTo(2.5f, 2.5f, 0f, false, true, 17f, 19.5f)
            lineTo(7f, 19.5f)
            arcTo(2.5f, 2.5f, 0f, false, true, 4.5f, 17f)
            lineTo(4.5f, 7f)
            arcTo(2.5f, 2.5f, 0f, false, true, 7f, 4.5f)
            close()
            moveTo(8f, 8.5f); lineTo(16f, 8.5f)
            moveTo(8f, 12.5f); lineTo(8.1f, 12.5f)
            moveTo(12f, 12.5f); lineTo(12.1f, 12.5f)
            moveTo(16f, 12.5f); lineTo(16.1f, 12.5f)
            moveTo(8f, 16f); lineTo(8.1f, 16f)
            moveTo(12f, 16f); lineTo(12.1f, 16f)
            moveTo(16f, 16f); lineTo(16.1f, 16f)
        }
    }

    val Clock: ImageVector = icon("Clock") {
        stroke(1.8f) {
            moveTo(12f, 4.5f)
            curveTo(7.9f, 4.5f, 4.5f, 7.9f, 4.5f, 12f)
            curveTo(4.5f, 16.1f, 7.9f, 19.5f, 12f, 19.5f)
            curveTo(16.1f, 19.5f, 19.5f, 16.1f, 19.5f, 12f)
            curveTo(19.5f, 7.9f, 16.1f, 4.5f, 12f, 4.5f)
            close()
            moveTo(12f, 8f); lineTo(12f, 12f); lineTo(15f, 14f)
        }
    }
}
