package io.writeopia.ui.utils

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.writeopia.sdk.models.story.StoryStep

/** The space added at the start of a step for each level of [StoryStep.depth]. */
val DEPTH_INDENT: Dp = 24.dp

/** Shifts the whole step to the right by its [StoryStep.depth], like an item of a sub-list. */
fun Modifier.depthIndent(step: StoryStep): Modifier {
    val depth = StoryStep.clampDepth(step.depth)
    return if (depth == 0) this else this.padding(start = DEPTH_INDENT * depth)
}
