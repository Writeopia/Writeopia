package io.writeopia.common.utils.icons.all

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Lucide's indent-increase: a chevron pointing right beside three lines. */
internal val IndentIncrease: ImageVector by lazy {
    indentIcon("io.writeopia.common.utils.icons.getIndentIncrease") {
        moveTo(3f, 8f)
        lineTo(7f, 12f)
        lineTo(3f, 16f)
    }
}

/** Lucide's indent-decrease: a chevron pointing left beside three lines. */
internal val IndentDecrease: ImageVector by lazy {
    indentIcon("io.writeopia.common.utils.icons.getIndentDecrease") {
        moveTo(7f, 8f)
        lineTo(3f, 12f)
        lineTo(7f, 16f)
    }
}

private fun indentIcon(name: String, chevron: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color(0xFF000000)),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero
        ) {
            chevron()
            moveTo(21f, 12f)
            lineTo(11f, 12f)
            moveTo(21f, 6f)
            lineTo(11f, 6f)
            moveTo(21f, 18f)
            lineTo(11f, 18f)
        }
    }.build()
