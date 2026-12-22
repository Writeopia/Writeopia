package io.writeopia.account.viewmodel

import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.response.BillingSubscriptionResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubscriptionControllerTest {

    private val stripeRenewing = BillingSubscriptionResponse("stripe", true, 1_800_000_000_000L, "January 15, 2027")
    private val stripeCancelled = stripeRenewing.copy(renews = false)

    private var readAnswer: ResultData<BillingSubscriptionResponse> = ResultData.Complete(stripeRenewing)
    private var cancelAnswer: suspend () -> ResultData<BillingSubscriptionResponse> = { ResultData.Complete(stripeCancelled) }
    private var reads = 0
    private var cancels = 0

    private fun TestScope.controller() = SubscriptionController(
        scope = TestScope(UnconfinedTestDispatcher(testScheduler)),
        read = {
            reads++
            readAnswer
        },
        cancel = {
            cancels++
            cancelAnswer()
        },
    )

    @Test
    fun `nothing is read or shown when not signed in`() = runTest {
        val controller = controller()

        controller.load(signedIn = false)

        assertEquals(SubscriptionUiState.Hidden, controller.state.value)
        assertEquals(0, reads)
    }

    @Test
    fun `a refresh shows what changed, and keeps what is shown when it fails`() = runTest {
        val controller = controller()
        controller.refresh()
        assertEquals(0, reads)

        controller.load(signedIn = true)
        readAnswer = ResultData.Error()
        controller.refresh()
        assertEquals(SubscriptionUiState.Shown(stripeRenewing), controller.state.value)

        readAnswer = ResultData.Complete(stripeCancelled)
        controller.refresh()
        assertEquals(SubscriptionUiState.Shown(stripeCancelled), controller.state.value)
    }

    @Test
    fun `a free account shows nothing`() = runTest {
        readAnswer = ResultData.Complete(BillingSubscriptionResponse())
        val controller = controller()

        controller.load(signedIn = true)

        assertEquals(SubscriptionUiState.Hidden, controller.state.value)
    }

    @Test
    fun `a Stripe subscription is cancelled once and then shows its end`() = runTest {
        val controller = controller()
        controller.load(signedIn = true)
        assertTrue((controller.state.value as SubscriptionUiState.Shown).canCancel)

        controller.cancelSubscription()
        controller.cancelSubscription()

        val shown = controller.state.value as SubscriptionUiState.Shown
        assertEquals(stripeCancelled, shown.subscription)
        assertFalse(shown.canCancel)
        assertEquals(1, cancels)
    }

    @Test
    fun `a second tap while the first cancellation runs sends nothing`() = runTest {
        val answer = CompletableDeferred<ResultData<BillingSubscriptionResponse>>()
        cancelAnswer = { answer.await() }
        val controller = controller()
        controller.load(signedIn = true)

        controller.cancelSubscription()
        assertTrue((controller.state.value as SubscriptionUiState.Shown).cancelling)
        controller.cancelSubscription()
        answer.complete(ResultData.Complete(stripeCancelled))

        assertEquals(1, cancels)
        assertFalse((controller.state.value as SubscriptionUiState.Shown).cancelling)
    }

    @Test
    fun `opening the settings again during a cancellation never shows the subscription renewing`() = runTest {
        val answer = CompletableDeferred<ResultData<BillingSubscriptionResponse>>()
        cancelAnswer = { answer.await() }
        val controller = controller()
        controller.load(signedIn = true)
        controller.cancelSubscription()

        // Closed and opened again: a read now could still see it renewing.
        controller.load(signedIn = true)
        answer.complete(ResultData.Complete(stripeCancelled))

        assertEquals(1, reads)
        assertEquals(SubscriptionUiState.Shown(stripeCancelled), controller.state.value)
    }

    @Test
    fun `a failed cancellation keeps the subscription and says so`() = runTest {
        cancelAnswer = { ResultData.Error() }
        val controller = controller()
        controller.load(signedIn = true)

        controller.cancelSubscription()

        val shown = controller.state.value as SubscriptionUiState.Shown
        assertTrue(shown.cancelFailed)
        assertTrue(shown.canCancel)

        controller.dismissCancelFailure()
        assertFalse((controller.state.value as SubscriptionUiState.Shown).cancelFailed)
    }

    @Test
    fun `a Google Play subscription is never cancelled from the app`() = runTest {
        readAnswer = ResultData.Complete(BillingSubscriptionResponse("google_play", true, 1L, "x"))
        val controller = controller()
        controller.load(signedIn = true)

        controller.cancelSubscription()

        val shown = controller.state.value as SubscriptionUiState.Shown
        assertTrue(shown.paidWithGooglePlay)
        assertFalse(shown.canCancel)
        assertEquals(0, cancels)
    }

    @Test
    fun `a read that fails can be tried again`() = runTest {
        readAnswer = ResultData.Error()
        val controller = controller()
        controller.load(signedIn = true)
        assertEquals(SubscriptionUiState.LoadFailed, controller.state.value)

        readAnswer = ResultData.Complete(stripeRenewing)
        controller.load(signedIn = true)
        assertEquals(SubscriptionUiState.Shown(stripeRenewing), controller.state.value)
    }
}
