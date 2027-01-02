package io.writeopia.auth.paywall

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PaywallScreenTest {

    private var checks = 0

    private fun ComposeUiTest.showPaywall(state: PaywallState) {
        setContent {
            WriteopiaTheme(darkTheme = false) {
                PaywallScreen(
                    stateFlow = MutableStateFlow(state),
                    isWeb = false,
                    onPremium = {},
                    onCheckAgain = { checks++ },
                    onSignOut = {},
                )
            }
        }
    }

    @Test
    fun `where the store sells check again is under the help button`() = runComposeUiTest {
        showPaywall(
            PaywallState(checking = false, answered = true, sellsInStore = true, canSubscribe = true)
        )

        onNodeWithTag("Paywall.checkAgain").assertDoesNotExist()

        onNodeWithTag("Paywall.help").performClick()
        onNodeWithTag("Paywall.checkAgain").assertIsDisplayed().performClick()

        assertEquals(1, checks)
        onNodeWithTag("Paywall.checkAgain").assertDoesNotExist()
    }

    @Test
    fun `elsewhere check again stays a button of the screen`() = runComposeUiTest {
        showPaywall(PaywallState(checking = false, answered = true, canCheckout = true))

        onNodeWithTag("Paywall.help").assertDoesNotExist()
        onNodeWithTag("Paywall.checkAgain").assertExists()
    }
}
