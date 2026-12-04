package io.writeopia.auth.v4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.writeopia.auth.workspace.WorkspaceSyncState
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class OnboardingV4UiTest {

    @Test
    fun `a tap on a space card enters that space`() = runComposeUiTest {
        var privateEntered = 0
        var openEntered = 0

        setContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                SpaceChoiceV4Screen(
                    darkTheme = false,
                    onOfflineSelected = { privateEntered++ },
                    onOnlineSelected = { openEntered++ },
                )
            }
        }

        onNodeWithTag(V4_PRIVATE_SPACE_CARD_TAG).performClick()
        onNodeWithTag(V4_OPEN_SPACE_CARD_TAG).performClick()

        assertEquals(1, privateEntered)
        assertEquals(1, openEntered)
    }

    @Test
    fun `holding a space card only previews it`() = runComposeUiTest {
        var privateEntered = 0

        setContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                SpaceChoiceV4Screen(
                    darkTheme = false,
                    onOfflineSelected = { privateEntered++ },
                    onOnlineSelected = {},
                )
            }
        }

        onNodeWithTag(V4_PRIVATE_SPACE_CARD_TAG).performTouchInput {
            down(center)
            advanceEventTime(1_000)
        }
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag(V4_PRIVATE_SPACE_CARD_TAG).performTouchInput { up() }
        mainClock.advanceTimeBy(500)

        assertEquals(0, privateEntered)
    }

    @Test
    fun `a click after a cancelled hold still enters`() = runComposeUiTest {
        var privateEntered = 0

        setContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                SpaceChoiceV4Screen(
                    darkTheme = false,
                    onOfflineSelected = { privateEntered++ },
                    onOnlineSelected = {},
                )
            }
        }

        // Hold, then slide off the card: the press is cancelled, no click.
        onNodeWithTag(V4_PRIVATE_SPACE_CARD_TAG).performTouchInput {
            down(center)
            advanceEventTime(1_000)
        }
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag(V4_PRIVATE_SPACE_CARD_TAG).performTouchInput {
            moveTo(Offset(center.x, -2_000f))
            up()
        }
        mainClock.advanceTimeBy(500)
        assertEquals(0, privateEntered)

        // An accessibility click (no press) enters.
        onNodeWithTag(V4_PRIVATE_SPACE_CARD_TAG).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, privateEntered)
    }

    @Test
    fun `sign in waits for both fields`() = runComposeUiTest {
        val email = MutableStateFlow("")
        val password = MutableStateFlow("")
        var requests = 0

        setContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                WelcomeBackV4Screen(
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

        onNodeWithTag("v4.login.signIn").assertIsNotEnabled()

        // The password alone is not enough.
        onNodeWithTag("v4.login.password").performTextInput("secret!23")
        onNodeWithTag("v4.login.signIn").assertIsNotEnabled()

        // Nor the email alone.
        password.value = ""
        onNodeWithTag("v4.login.email").performTextInput("ana@writeopia.io")
        onNodeWithTag("v4.login.signIn").assertIsNotEnabled()

        onNodeWithTag("v4.login.password").performTextInput("secret!23")
        onNodeWithTag("v4.login.signIn").assertIsEnabled().performClick()
        assertEquals(1, requests)
    }

    @Test
    fun `a code is verified only once it has six digits`() = runComposeUiTest {
        val code = MutableStateFlow("")
        var verified = 0

        setContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                CodeStepV4Screen(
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

        onNodeWithTag("v4.code").performTextInput("12a34")
        assertEquals("1234", code.value)
        onNodeWithTag("v4.code.verify").assertIsNotEnabled()

        onNodeWithTag("v4.code").performTextInput("5678")
        assertEquals("123456", code.value)
        onNodeWithTag("v4.code.verify").assertIsEnabled().performClick()
        assertEquals(1, verified)
    }

    @Test
    fun `a failed sync still lets the person go on`() = runComposeUiTest {
        var continued = 0

        setContent {
            Box(Modifier.size(412.dp, 892.dp)) {
                WorkspaceSyncV4Screen(
                    darkTheme = true,
                    state = WorkspaceSyncState.FAILED,
                    onContinue = { continued++ },
                )
            }
        }

        onNodeWithTag("v4.sync.continue").performClick()
        assertEquals(1, continued)
    }
}
