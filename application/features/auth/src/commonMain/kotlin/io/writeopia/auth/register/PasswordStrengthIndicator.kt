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
import io.writeopia.auth.utils.PasswordStrength
import io.writeopia.auth.utils.PasswordValidationResult
import io.writeopia.auth.utils.PasswordValidator
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme
import io.writeopia.resources.WrStrings

/** Three bars for the strength of a new password and the two rules it must meet. */
@Composable
fun PasswordStrengthIndicator(validationResult: PasswordValidationResult, modifier: Modifier = Modifier) {
    val colors = WrTheme.colors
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

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)) {
        Row(horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s50)) {
            repeat(3) { index ->
                val color by animateColorAsState(if (index < filled) strengthColor else colors.borderSubtle)
                Box(Modifier.weight(1f).height(WrTheme.space.s50).background(color, CircleShape))
            }
        }

        Requirement(WrStrings.obAtLeastCharacters(PasswordValidator.MIN_LENGTH), validationResult.hasMinLength)
        Requirement(WrStrings.obOneSpecialCharacter(), validationResult.hasSpecialChar)
    }
}

@Composable
private fun Requirement(text: String, met: Boolean) {
    val colors = WrTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100)) {
        Icon(
            imageVector = if (met) WrIcons.circleCheck else WrIcons.circle,
            contentDescription = null,
            tint = if (met) colors.success else colors.iconTertiary,
            modifier = Modifier.size(WrTheme.size.iconSm)
        )
        Text(text, style = WrTheme.type.bodySmall, color = if (met) colors.textPrimary else colors.textTertiary)
    }
}
