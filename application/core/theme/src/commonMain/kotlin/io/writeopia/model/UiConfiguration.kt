package io.writeopia.model

data class UiConfiguration(
    val userId: String,
    val colorThemeOption: ColorThemeOption,
    val accentColor: AccentColor = AccentColor.DYNAMIC,
    /**
     * The width of the side menu in dp, as the person dragged it; null until they do, so each
     * platform applies its default. Dp, not pixels, so it looks the same on every screen density.
     */
    val sideMenuWidthDp: Float? = null,
    val font: Font = Font.SYSTEM,
    /** The AI the user picked; null until a choice is made, so each platform applies its default. */
    val aiProvider: AiProvider? = null,
)
