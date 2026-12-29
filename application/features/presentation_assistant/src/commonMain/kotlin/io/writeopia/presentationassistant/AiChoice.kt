package io.writeopia.presentationassistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.feedback.WrPill
import io.writeopia.designsystem.feedback.WrPillKind
import io.writeopia.resources.LocalPresentationStrings
import io.writeopia.theme.WriteopiaTheme

/**
 * At the top of the wizard: the selection of the AI while there is more than one and nothing was
 * asked yet, and from then on a badge with the one in use.
 */
@Composable
internal fun AiChoice(state: PresentationAiState, onPick: (PresentationAi) -> Unit, modifier: Modifier = Modifier) {
    if (state.options.size < 2) {
        val tagged = modifier.testTag("PresentationAssistant.aiBadge")
        when (state.selected) {
            PresentationAi.CLOUD -> WrPill(LocalPresentationStrings.badgeCloud(), WrPillKind.SUCCESS, tagged)
            PresentationAi.LOCAL -> WrPill(LocalPresentationStrings.badgeLocal(), WrPillKind.INFO, tagged)
        }
        return
    }

    val colors = WriteopiaTheme.palette
    Row(modifier.background(colors.bgPressed, CircleShape).padding(WrSpacing.s50).selectableGroup()) {
        state.options.forEach { option ->
            val isSelected = option == state.selected
            Text(
                text = when (option) {
                    PresentationAi.CLOUD -> LocalPresentationStrings.optionCloud()
                    PresentationAi.LOCAL -> LocalPresentationStrings.optionLocal()
                },
                style = WrTypography.labelMedium,
                color = if (isSelected) colors.textPrimary else colors.textSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (isSelected) colors.bgCanvas else Color.Transparent)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onPick(option) }
                    .padding(horizontal = WrSpacing.s150, vertical = WrSpacing.s50)
                    .testTag("PresentationAssistant.ai.${option.name.lowercase()}"),
            )
        }
    }
}
