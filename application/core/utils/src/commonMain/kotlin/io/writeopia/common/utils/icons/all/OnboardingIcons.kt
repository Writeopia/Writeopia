package io.writeopia.common.utils.icons.all

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/*
 * Lucide icons (ISC license) used by the onboarding screens, like the SF Symbols of the native
 * apps. Circles and rectangles are written as paths.
 */

private fun lucide(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(
        name = "io.writeopia.common.utils.icons.all.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        paths.forEach { data ->
            addPath(
                pathData = addPathNodes(data),
                fill = null,
                stroke = SolidColor(Color(0xFF000000)),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

private const val CIRCLE_10 = "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0"

internal val Mail: ImageVector by lazy {
    lucide(
        "Mail",
        "M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2H4a2 2 0 0 1 -2 -2V6a2 2 0 0 1 2 -2z",
        "m22 7 -8.97 5.7a1.94 1.94 0 0 1 -2.06 0L2 7"
    )
}

internal val AtSign: ImageVector by lazy {
    lucide("AtSign", "M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0", "M16 8v5a3 3 0 0 0 6 0v-1a10 10 0 1 0 -4 8")
}

internal val Hash: ImageVector by lazy {
    lucide("Hash", "M4 9h16", "M4 15h16", "M10 3 8 21", "M16 3l-2 18")
}

internal val Cloud: ImageVector by lazy {
    lucide("Cloud", "M17.5 19H9a7 7 0 1 1 6.71 -9h1.79a4.5 4.5 0 1 1 0 9Z")
}

internal val Info: ImageVector by lazy {
    lucide("Info", CIRCLE_10, "M12 16v-4", "M12 8h.01")
}

internal val CircleHelp: ImageVector by lazy {
    lucide("CircleHelp", CIRCLE_10, "M9.09 9a3 3 0 0 1 5.83 1c0 2 -3 3 -3 3", "M12 17h.01")
}

internal val TriangleAlert: ImageVector by lazy {
    lucide(
        "TriangleAlert",
        "m21.73 18 -8 -14a2 2 0 0 0 -3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73 -3",
        "M12 9v4",
        "M12 17h.01"
    )
}

internal val CircleCheck: ImageVector by lazy {
    lucide("CircleCheck", CIRCLE_10, "m9 12 2 2 4 -4")
}

internal val Circle: ImageVector by lazy {
    lucide("Circle", CIRCLE_10)
}
