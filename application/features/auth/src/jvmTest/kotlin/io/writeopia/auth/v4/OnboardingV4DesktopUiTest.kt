package io.writeopia.auth.v4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.download.DownloadState
import io.writeopia.commonui.v4.LocalWrV4Input
import io.writeopia.commonui.v4.WrV4Input
import io.writeopia.controller.LocalAiConfigController
import io.writeopia.model.LocalAiWizardState
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

/** The v4 onboarding with a pointer (desktop and web), and the setup steps of the desktop. */
@OptIn(ExperimentalTestApi::class)
class OnboardingV4DesktopUiTest {

    @Test
    fun `with a pointer a slow click still enters`() = runComposeUiTest {
        var privateEntered = 0

        setContent {
            CompositionLocalProvider(LocalWrV4Input provides WrV4Input.POINTER) {
                Box(Modifier.size(1100.dp, 800.dp)) {
                    SpaceChoiceV4Screen(
                        darkTheme = false,
                        onOfflineSelected = { privateEntered++ },
                        onOnlineSelected = {},
                    )
                }
            }
        }

        // A hold previews on a phone; with a mouse it's only a slow click.
        onNodeWithTag(V4_PRIVATE_SPACE_CARD_TAG).performMouseInput {
            moveTo(center)
            press()
            advanceEventTime(1_000)
        }
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag(V4_PRIVATE_SPACE_CARD_TAG).performMouseInput { release() }
        mainClock.advanceTimeBy(500)

        assertEquals(1, privateEntered)
    }

    @Test
    fun `continue opens the wizard while the local AI has no model`() = runComposeUiTest {
        val controller = FakeLocalAiConfigController()
        var continued = 0

        setContent {
            Box(Modifier.size(1100.dp, 800.dp)) {
                LocalAiSetupV4Screen(
                    darkTheme = false,
                    controller = controller,
                    onContinue = { continued++ },
                    navigateBack = {},
                )
            }
        }

        onNodeWithTag(V4_SETUP_AI_CONTINUE_TAG).performClick()
        assertEquals(1, controller.wizardOpened)
        assertEquals(0, continued)

        controller.wizardState.value = LocalAiWizardState.Closed
        onNodeWithTag(V4_SETUP_AI_SKIP_TAG).performClick()
        assertEquals(1, continued)
    }

    @Test
    fun `continue goes on once the local AI is ready`() = runComposeUiTest {
        val controller = FakeLocalAiConfigController(
            models = ResultData.Complete(listOf("llama3.2")),
            selected = "llama3.2",
        )
        var continued = 0

        setContent {
            Box(Modifier.size(1100.dp, 800.dp)) {
                LocalAiSetupV4Screen(
                    darkTheme = true,
                    controller = controller,
                    onContinue = { continued++ },
                    navigateBack = {},
                )
            }
        }

        onNodeWithText("llama3.2").assertExists()
        onNodeWithTag(V4_SETUP_AI_CONTINUE_TAG).performClick()
        assertEquals(1, continued)
        assertEquals(0, controller.wizardOpened)
    }

    @Test
    fun `the folder field chooses the folder`() = runComposeUiTest {
        var chosen = 0
        var continued = 0

        setContent {
            Box(Modifier.size(1100.dp, 800.dp)) {
                LocalFolderSetupV4Screen(
                    darkTheme = false,
                    folderPath = "",
                    chooseFolder = { chosen++ },
                    onContinue = { continued++ },
                    navigateBack = {},
                )
            }
        }

        onNodeWithTag(V4_SETUP_FOLDER_CHOOSE_TAG).performClick()
        onNodeWithTag(V4_SETUP_FOLDER_CONTINUE_TAG).performClick()
        assertEquals(1, chosen)
        assertEquals(1, continued)
    }
}

private class FakeLocalAiConfigController(
    models: ResultData<List<String>> = ResultData.Error(),
    selected: String = "",
) : LocalAiConfigController {
    var wizardOpened = 0

    override val localAiSelectedModelState = MutableStateFlow(selected)
    override val localAiUrl = MutableStateFlow("http://localhost:11434")
    override val modelsForUrl = MutableStateFlow(models)
    override val downloadModelState = MutableStateFlow<ResultData<DownloadState>>(ResultData.Idle())
    override val autoConfigureState = MutableStateFlow<ResultData<Unit>>(ResultData.Idle())
    override val wizardState = MutableStateFlow<LocalAiWizardState>(LocalAiWizardState.Closed)

    override fun changeLocalAiUrl(url: String) {
        localAiUrl.value = url
    }

    override fun selectLocalAiModel(model: String) {
        localAiSelectedModelState.value = model
    }

    override fun retryModels() = Unit

    override fun modelToDownload(model: String, onComplete: () -> Unit) = Unit

    override fun deleteModel(model: String) = Unit

    override fun autoConfigure() = Unit

    override fun openWizard() {
        wizardOpened++
    }

    override fun closeWizard() {
        wizardState.value = LocalAiWizardState.Closed
    }

    override fun selectProviderAndModel(providerUrl: String, modelName: String, onDownloadStarted: () -> Unit) = Unit
}
