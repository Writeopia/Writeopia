package io.writeopia.auth.menu

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class AuthMenuTabOrderTest {

    private fun androidx.compose.ui.test.ComposeUiTest.showLogin(email: String = "", password: String = "") {
        setContent {
            CompositionLocalProvider(LocalPlatform provides PlatformType.DESKTOP) {
                WriteopiaTheme(darkTheme = false) {
                    AuthMenuScreen(
                        emailState = MutableStateFlow(email),
                        passwordState = MutableStateFlow(password),
                        loginState = MutableStateFlow(ResultData.Idle()),
                        accountDeletionPending = MutableStateFlow(false),
                        emailChanged = {},
                        passwordChanged = {},
                        onLoginRequest = {},
                        navigateToRegister = {},
                        navigateToForgotPassword = {},
                        navigateUp = {},
                        navigateNext = {},
                        navigateToAccountDeletionPending = {},
                    )
                }
            }
        }
    }

    @Test
    fun `tab goes from the email to the password`() = runComposeUiTest {
        showLogin()

        onNodeWithTag("AuthMenu.email").performClick()
        onNodeWithTag("AuthMenu.email").performKeyInput { pressKey(Key.Tab) }

        onNodeWithTag("AuthMenu.password").assertIsFocused()
    }

    @Test
    fun `shift tab goes from the password back to the email`() = runComposeUiTest {
        showLogin()

        onNodeWithTag("AuthMenu.password").performClick()
        onNodeWithTag("AuthMenu.password").performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }

        onNodeWithTag("AuthMenu.email").assertIsFocused()
    }

    @Test
    fun `tab goes from the password to forgot password, then to sign in`() = runComposeUiTest {
        showLogin(email = "ana@example.com", password = "secret")

        onNodeWithTag("AuthMenu.password").performClick()
        onNodeWithTag("AuthMenu.password").performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("AuthMenu.forgotPassword").assertIsFocused()

        onNodeWithTag("AuthMenu.forgotPassword").performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("AuthMenu.signIn").assertIsFocused()
    }
}
