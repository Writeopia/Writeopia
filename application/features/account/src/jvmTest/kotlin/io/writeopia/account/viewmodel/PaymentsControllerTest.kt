package io.writeopia.account.viewmodel

import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.response.BillingPaymentResponse
import io.writeopia.sdk.serialization.response.BillingPaymentsResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PaymentsControllerTest {

    private val payment = BillingPaymentResponse("in_1", 500, "USD", "$5.00", 1_800_000_000_000L, "January 15, 2027")
    private var payments: suspend () -> ResultData<BillingPaymentsResponse> =
        { ResultData.Complete(BillingPaymentsResponse(listOf(payment))) }
    private var page: suspend () -> ResultData<String> = { ResultData.Complete("https://billing.stripe.com/1") }
    private val opened = mutableListOf<String>()

    private fun TestScope.controller() = PaymentsController(
        scope = TestScope(UnconfinedTestDispatcher(testScheduler)),
        read = { payments() },
        stripePageUrl = { page() },
    )

    @Test
    fun `the payments load, and can be tried again after a failure`() = runTest {
        val loaded = payments
        val answer = CompletableDeferred<ResultData<BillingPaymentsResponse>>()
        payments = { answer.await() }
        val controller = controller()

        controller.load()
        assertEquals(PaymentsUiState.Loading, controller.payments.value)
        answer.complete(ResultData.Error())
        assertEquals(PaymentsUiState.LoadFailed, controller.payments.value)

        payments = loaded
        controller.load()
        assertEquals(PaymentsUiState.Loaded(listOf(payment)), controller.payments.value)
    }

    @Test
    fun `the Stripe page opens once it is made`() = runTest {
        val answer = CompletableDeferred<ResultData<String>>()
        page = { answer.await() }
        val controller = controller()

        controller.openStripePage { opened += it }
        controller.openStripePage { opened += it }
        assertEquals(StripePageState.OPENING, controller.stripePage.value)

        answer.complete(ResultData.Complete("https://billing.stripe.com/1"))
        assertEquals(StripePageState.IDLE, controller.stripePage.value)
        assertEquals(listOf("https://billing.stripe.com/1"), opened)
    }

    @Test
    fun `a Stripe page that can't be made says so`() = runTest {
        page = { ResultData.Error() }
        val controller = controller()

        controller.openStripePage { opened += it }

        assertEquals(StripePageState.FAILED, controller.stripePage.value)
        assertEquals(emptyList(), opened)
    }

    @Test
    fun `closing while the Stripe page is made opens nothing`() = runTest {
        val answer = CompletableDeferred<ResultData<String>>()
        page = { answer.await() }
        val controller = controller()
        controller.openStripePage { opened += it }

        controller.close()
        answer.complete(ResultData.Complete("https://billing.stripe.com/1"))

        assertEquals(StripePageState.IDLE, controller.stripePage.value)
        assertEquals(emptyList(), opened)
    }
}
