package io.writeopia.auth.onboarding

import io.writeopia.auth.spacechoice.OPEN_SPACE_CARD_TAG
import io.writeopia.auth.spacechoice.PRIVATE_SPACE_CARD_TAG
import io.writeopia.auth.spacechoice.SpaceChoiceScreen
import io.writeopia.auth.workspace.WorkspaceSyncScreen
import io.writeopia.auth.email.CodeStepScreen
import io.writeopia.auth.menu.WelcomeBackScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.writeopia.auth.workspace.WorkspaceSyncState
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class OnboardingUiTest {

    @Test
    fun `a tap on a space card enters that space`() = runComposeUiTest {
        var privateEntered = 0
        var openEntered = 0

        setMobileContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                SpaceChoiceScreen(
                    darkTheme = false,
                    onOfflineSelected = { privateEntered++ },
                    onOnlineSelected = { openEntered++ },
                )
            }
        }

        onNodeWithTag(PRIVATE_SPACE_CARD_TAG).performClick()
        onNodeWithTag(OPEN_SPACE_CARD_TAG).performClick()

        assertEquals(1, privateEntered)
        assertEquals(1, openEntered)
    }

    @Test
    fun `holding a space card only previews it`() = runComposeUiTest {
        var privateEntered = 0

        setMobileContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                SpaceChoiceScreen(
                    darkTheme = false,
                    onOfflineSelected = { privateEntered++ },
                    onOnlineSelected = {},
                )
            }
        }

        onNodeWithTag(PRIVATE_SPACE_CARD_TAG).performTouchInput {
            down(center)
            advanceEventTime(1_000)
        }
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag(PRIVATE_SPACE_CARD_TAG).assertIsSelected()
        onNodeWithTag(PRIVATE_SPACE_CARD_TAG).performTouchInput { up() }
        mainClock.advanceTimeBy(500)

        onNodeWithTag(PRIVATE_SPACE_CARD_TAG).assertIsNotSelected()
        assertEquals(0, privateEntered)
    }

    @Test
    fun `a click after a cancelled hold still enters`() = runComposeUiTest {
        var privateEntered = 0

        setMobileContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                SpaceChoiceScreen(
                    darkTheme = false,
                    onOfflineSelected = { privateEntered++ },
                    onOnlineSelected = {},
                )
            }
        }

        // Hold, then slide off the card: the press is cancelled, no click.
        onNodeWithTag(PRIVATE_SPACE_CARD_TAG).performTouchInput {
            down(center)
            advanceEventTime(1_000)
        }
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag(PRIVATE_SPACE_CARD_TAG).performTouchInput {
            moveTo(Offset(center.x, -2_000f))
            up()
        }
        mainClock.advanceTimeBy(500)
        assertEquals(0, privateEntered)

        // An accessibility click (no press) enters.
        onNodeWithTag(PRIVATE_SPACE_CARD_TAG).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, privateEntered)
    }

    @Test
    fun `sign in waits for both fields`() = runComposeUiTest {
        val email = MutableStateFlow("")
        val password = MutableStateFlow("")
        var requests = 0

        setMobileContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                WelcomeBackScreen(
                    darkTheme = false,
                    emailState = email,
                    passwordState = password,
                    loginState = MutableStateFlow(ResultData.Idle()),
                    accountDeletionPending = MutableStateFlow(false),
                    emailChanged = { email.value = it },
                    passwordChanged = { password.value = it },
                    onLoginRequest = { requests++ },
                    onGoogleLoginRequest = {},
                    onGoogleSignInFailed = {},
                    navigateToRegister = {},
                    navigateToForgotPassword = {},
                    navigateUp = {},
                    navigateNext = {},
                    navigateToAccountDeletionPending = {},
                )
            }
        }

        onNodeWithTag("onboarding.login.signIn").assertIsNotEnabled()

        // The password alone is not enough.
        onNodeWithTag("onboarding.login.password").performTextInput("secret!23")
        onNodeWithTag("onboarding.login.signIn").assertIsNotEnabled()

        // Nor the email alone.
        password.value = ""
        onNodeWithTag("onboarding.login.email").performTextInput("ana@writeopia.io")
        onNodeWithTag("onboarding.login.signIn").assertIsNotEnabled()

        onNodeWithTag("onboarding.login.password").performTextInput("secret!23")
        onNodeWithTag("onboarding.login.signIn").assertIsEnabled().performClick()
        assertEquals(1, requests)
    }

    @Test
    fun `a code is verified only once it has six digits`() = runComposeUiTest {
        val code = MutableStateFlow("")
        var verified = 0

        setMobileContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                CodeStepScreen(
                    darkTheme = false,
                    title = "Verify your email",
                    subtitle = { "If $it can be used to register, we sent a code to it." },
                    fieldLabel = "Code",
                    actionLabel = "Verify code",
                    emailState = MutableStateFlow("ana@writeopia.io"),
                    codeState = code,
                    verifyState = MutableStateFlow(ResultData.Idle()),
                    resendState = MutableStateFlow(ResultData.Idle()),
                    resendCooldownSeconds = MutableStateFlow(0),
                    codeChanged = { code.value = it },
                    onVerify = { verified++ },
                    onResend = {},
                    navigateBack = {},
                )
            }
        }

        onNodeWithTag("onboarding.code").performTextInput("12a34")
        assertEquals("1234", code.value)
        onNodeWithTag("onboarding.code.verify").assertIsNotEnabled()

        onNodeWithTag("onboarding.code").performTextInput("5678")
        assertEquals("123456", code.value)
        onNodeWithTag("onboarding.code.verify").assertIsEnabled().performClick()
        assertEquals(1, verified)
    }

    @Test
    fun `a failed sync still lets the person go on`() = runComposeUiTest {
        var continued = 0

        setMobileContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                WorkspaceSyncScreen(
                    darkTheme = true,
                    state = WorkspaceSyncState.FAILED,
                    onContinue = { continued++ },
                )
            }
        }

        onNodeWithTag("onboarding.sync.continue").performClick()
        assertEquals(1, continued)
    }
}

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.setMobileContent(content: @Composable () -> Unit) {
    setContent {
        CompositionLocalProvider(LocalPlatform provides PlatformType.MOBILE_PORTRAIT, content = content)
    }
}
