package io.writeopia.repository

import io.writeopia.model.AccentColor
import io.writeopia.model.AiProvider
import io.writeopia.model.ColorThemeOption
import io.writeopia.model.Font
import io.writeopia.model.UiConfiguration
import kotlinx.browser.localStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class UiConfigurationLocalStorageRepository : UiConfigurationRepository {

    private val configurationState = MutableStateFlow(
        UiConfiguration(
            userId = "disconnected_user",
            colorThemeOption = ColorThemeOption.SYSTEM
        )
    )

    override suspend fun insertUiConfiguration(uiConfiguration: UiConfiguration) {
        saveToLocalStorage(uiConfiguration)
        configurationState.value = uiConfiguration
    }

    override suspend fun getUiConfigurationEntity(userId: String): UiConfiguration = configurationState.value

    override suspend fun updateConfiguration(
        userId: String,
        change: (UiConfiguration) -> UiConfiguration
    ) {
        val updated = configurationState.value.let(change)
        saveToLocalStorage(updated)
        configurationState.value = updated
    }

    override fun listenForUiConfiguration(
        getUserId: String,
        coroutineScope: CoroutineScope
    ): Flow<UiConfiguration?> {
        coroutineScope.launch(Dispatchers.Default) {
            val config = loadFromLocalStorage(getUserId)
            if (config != null) {
                configurationState.value = config
            }
        }

        return configurationState
    }

    private fun saveToLocalStorage(config: UiConfiguration) {
        val prefix = "writeopia_ui_${config.userId}_"
        localStorage.setItem("${prefix}color_theme", config.colorThemeOption.theme)
        localStorage.setItem("${prefix}accent_color", config.accentColor.id)
        // side_menu_width_dp, not the older side_menu_width, which was in pixels.
        config.sideMenuWidthDp?.let { width -> localStorage.setItem("${prefix}side_menu_width_dp", width.toString()) }
        localStorage.setItem("${prefix}font", config.font.label)
        config.aiProvider?.let { provider -> localStorage.setItem("${prefix}ai_provider", provider.id) }
    }

    private fun loadFromLocalStorage(userId: String): UiConfiguration? {
        val prefix = "writeopia_ui_${userId}_"
        val colorTheme = localStorage.getItem("${prefix}color_theme")
        val accentColor = localStorage.getItem("${prefix}accent_color")
        val sideMenuWidthDp = localStorage.getItem("${prefix}side_menu_width_dp")
        val font = localStorage.getItem("${prefix}font")
        val aiProvider = localStorage.getItem("${prefix}ai_provider")

        // If no data exists, return null
        if (
            colorTheme == null &&
            accentColor == null &&
            sideMenuWidthDp == null &&
            font == null &&
            aiProvider == null
        ) {
            return null
        }

        return UiConfiguration(
            userId = userId,
            colorThemeOption = ColorThemeOption.fromText(colorTheme) ?: ColorThemeOption.SYSTEM,
            accentColor = AccentColor.fromId(accentColor),
            sideMenuWidthDp = sideMenuWidthDp?.toFloatOrNull(),
            font = font?.let { runCatching { Font.fromLabel(it) }.getOrNull() } ?: Font.SYSTEM,
            aiProvider = AiProvider.fromId(aiProvider)
        )
    }

    companion object {
        private var instance: UiConfigurationLocalStorageRepository? = null

        fun singleton(): UiConfigurationLocalStorageRepository =
            instance ?: UiConfigurationLocalStorageRepository().also {
                instance = it
            }
    }
}
