package io.writeopia.commonui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/** The dim drawn over a screen while something floats over it (the add menu of the phone). */
val SCREEN_DIM_COLOR = Color.Black.copy(alpha = 0.32f)

/**
 * Lets a screen dim the bars the app draws around it (the bottom navigation bar), which are
 * outside the screen: while [onTap] is set the bars are dimmed like the screen, and a tap on
 * them calls it (to close what dimmed them).
 */
@Stable
class BarsDim {
    var onTap: (() -> Unit)? by mutableStateOf(null)
        private set

    fun dim(onTap: () -> Unit) {
        this.onTap = onTap
    }

    fun clear() {
        onTap = null
    }
}

val LocalBarsDim: ProvidableCompositionLocal<BarsDim?> = staticCompositionLocalOf { null }

/** Dims the app's bars while [dimmed], a tap on them calling [onTap]. */
@Composable
fun DimBars(dimmed: Boolean, onTap: () -> Unit) {
    val barsDim = LocalBarsDim.current ?: return
    DisposableEffect(barsDim, dimmed) {
        if (dimmed) barsDim.dim(onTap)
        onDispose { if (dimmed) barsDim.clear() }
    }
}

/** Draws the dim of [barsDim] over the bar it is placed in (give it `Modifier.matchParentSize()`). */
@Composable
fun BarsDimOverlay(barsDim: BarsDim, durationMillis: Int, modifier: Modifier = Modifier) {
    val onTap = barsDim.onTap
    AnimatedVisibility(
        visible = onTap != null,
        enter = fadeIn(tween(durationMillis)),
        exit = fadeOut(tween(durationMillis)),
        modifier = modifier,
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(SCREEN_DIM_COLOR)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { barsDim.onTap?.invoke() },
                )
        )
    }
}
