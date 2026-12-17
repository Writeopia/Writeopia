package io.writeopia.extensions

import io.writeopia.app.sql.UiConfigurationEntity
import io.writeopia.model.AccentColor
import io.writeopia.model.AiProvider
import io.writeopia.model.ColorThemeOption
import io.writeopia.model.Font
import io.writeopia.model.UiConfiguration

fun UiConfiguration.toEntity() = UiConfigurationEntity(
    user_id = userId,
    color_theme_option = colorThemeOption.theme,
    accent_color = accentColor.id,
    side_menu_width = null,
    side_menu_width_dp = sideMenuWidthDp?.toDouble(),
    font_family = font.label,
    ai_provider = aiProvider?.id
)

fun UiConfigurationEntity.toModel() = UiConfiguration(
    userId = user_id,
    colorThemeOption = ColorThemeOption.fromText(color_theme_option) ?: ColorThemeOption.SYSTEM,
    accentColor = AccentColor.fromId(accent_color),
    sideMenuWidthDp = side_menu_width_dp?.toFloat(),
    font = Font.fromLabel(font_family),
    aiProvider = AiProvider.fromId(ai_provider)
)
