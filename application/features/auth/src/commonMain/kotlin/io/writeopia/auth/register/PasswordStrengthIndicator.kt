package io.writeopia.auth.register

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import io.writeopia.auth.utils.PasswordStrength
import io.writeopia.auth.utils.PasswordValidationResult
import io.writeopia.auth.utils.PasswordValidator
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrSizes

/** Three bars for the strength of a new password and the two rules it must meet. */
@Composable
fun PasswordStrengthIndicator(validationResult: PasswordValidationResult, modifier: Modifier = Modifier) {
    val colors = WriteopiaTheme.palette
    val strengthColor = when (validationResult.strength) {
        PasswordStrength.NONE, PasswordStrength.WEAK -> colors.danger
        PasswordStrength.MEDIUM -> colors.warning
        PasswordStrength.STRONG -> colors.success
    }
    val filled = when (validationResult.strength) {
        PasswordStrength.NONE -> 0
        PasswordStrength.WEAK -> 1
        PasswordStrength.MEDIUM -> 2
        PasswordStrength.STRONG -> 3
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
        // The bars only show colors: screen readers hear the strength, told again as it changes.
        val strengthLabel = when (validationResult.strength) {
            PasswordStrength.NONE -> null
            PasswordStrength.WEAK -> WrStrings.passwordWeak()
            PasswordStrength.MEDIUM -> WrStrings.passwordMedium()
            PasswordStrength.STRONG -> WrStrings.passwordStrong()
        }
        Row(
            modifier = Modifier.semantics {
                if (strengthLabel != null) {
                    contentDescription = strengthLabel
                    liveRegion = LiveRegionMode.Polite
                }
            },
            horizontalArrangement = Arrangement.spacedBy(WrSpacing.s50)
        ) {
            repeat(3) { index ->
                val color by animateColorAsState(if (index < filled) strengthColor else colors.borderSubtle)
                Box(Modifier.weight(1f).height(WrSpacing.s50).background(color, CircleShape))
            }
        }

        Requirement(WrStrings.obAtLeastCharacters(PasswordValidator.MIN_LENGTH), validationResult.hasMinLength)
        Requirement(WrStrings.obOneSpecialCharacter(), validationResult.hasSpecialChar)
    }
}

@Composable
private fun Requirement(text: String, met: Boolean) {
    val colors = WriteopiaTheme.palette
    // Read as a checked or unchecked item, in the words of the screen reader.
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) {
            toggleableState = if (met) ToggleableState.On else ToggleableState.Off
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100)
    ) {
        Icon(
            imageVector = if (met) WrIcons.circleCheck else WrIcons.circle,
            contentDescription = null,
            tint = if (met) colors.success else colors.iconTertiary,
            modifier = Modifier.size(WrSizes.iconSm)
        )
        Text(text, style = WrTypography.bodySmall, color = if (met) colors.textPrimary else colors.textTertiary)
    }
}
