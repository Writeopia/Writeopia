package io.writeopia.ui.model

import io.writeopia.sdk.model.story.Selection
import io.writeopia.sdk.models.story.StoryStep

/**
 * Class meant to be draw in the screen. It contains both the information of a story step and
 * meta information and the state of the TextEditor like if the message is selected
 */
data class DrawStory(
    val storyStep: StoryStep,
    val position: String,
    val isSelected: Boolean = false,
    val cursor: Selection? = null,
    val extraInfo: Map<String, Any> = emptyMap()
) {

    val desktopKey = storyStep.key + isSelected.let { if (it) 1 else 0 }

    /**
     * The step's [StoryStep.id], not its local id: a line break, a span or a typed update gives
     * the step a new local id, and a new key would throw away the field being typed in. The
     * focus would then leave every field until the next line was drawn, which closes the virtual
     * keyboard for a moment when that line is below the screen. The drawers follow the new
     * local id themselves (TextDrawer resets its text).
     */
    val mobileKey = storyStep.id.hashCode() + isSelected.let { if (it) 1 else 0 }
}
