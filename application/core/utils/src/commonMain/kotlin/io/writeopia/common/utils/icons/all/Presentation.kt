package io.writeopia.common.utils.icons.all
/*
* Lucide's "presentation" (ISC license), like the other icons of this folder.
*/

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

internal val Presentation: ImageVector
    get() {
        if (_Presentation != null) {
            return _Presentation!!
        }
        _Presentation = ImageVector.Builder(
            name = "io.writeopia.common.utils.icons.getPresentation",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                fillAlpha = 1.0f,
                stroke = SolidColor(Color(0xFF000000)),
                strokeAlpha = 1.0f,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                strokeLineMiter = 1.0f,
                pathFillType = PathFillType.NonZero
            ) {
                // The bar the screen hangs from
                moveTo(2f, 3f)
                horizontalLineToRelative(20f)
                // The screen
                moveTo(21f, 3f)
                verticalLineToRelative(11f)
                arcToRelative(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, -2f, 2f)
                horizontalLineTo(5f)
                arcToRelative(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, -2f, -2f)
                verticalLineTo(3f)
                // The stand
                moveTo(7f, 21f)
                lineToRelative(5f, -5f)
                lineToRelative(5f, 5f)
            }
        }.build()
        return _Presentation!!
    }

private var _Presentation: ImageVector? = null
