package io.writeopia.account.ui

import io.writeopia.account.viewmodel.SubscriptionUiState
import io.writeopia.sdk.serialization.response.BillingSubscriptionResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubscriptionStorePageTest {

    private fun shown(source: String?) =
        SubscriptionUiState.Shown(BillingSubscriptionResponse(source = source, renews = true))

    @Test
    fun `each store opens its own subscriptions page and Stripe none`() {
        assertEquals(GOOGLE_PLAY_SUBSCRIPTIONS, shown("google_play").storePage())
        assertEquals(APP_STORE_SUBSCRIPTIONS, shown("app_store").storePage())
        assertNull(shown("stripe").storePage())
    }

    @Test
    fun `only Stripe is cancelled from the app`() {
        assertTrue(shown("stripe").canCancel)
        assertFalse(shown("app_store").canCancel)
        assertTrue(shown("app_store").paidWithAppStore)
    }
}
