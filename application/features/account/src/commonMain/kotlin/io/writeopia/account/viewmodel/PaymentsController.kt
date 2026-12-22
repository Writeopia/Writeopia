package io.writeopia.account.viewmodel

import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.response.BillingPaymentResponse
import io.writeopia.sdk.serialization.response.BillingPaymentsResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The payment history in "Manage subscription". */
sealed interface PaymentsUiState {
    data object Loading : PaymentsUiState

    data object LoadFailed : PaymentsUiState

    /** Newest first; empty when nothing was paid with Stripe. */
    data class Loaded(val payments: List<BillingPaymentResponse>) : PaymentsUiState
}

/** The Stripe page behind "Manage payment", which the backend makes when asked. */
enum class StripePageState { IDLE, OPENING, FAILED }

/** What "Manage subscription" reads while it is open: the payments, and the Stripe page. */
class PaymentsController(
    private val scope: CoroutineScope,
    /** `BillingApi.payments`, with the device languages and time zone. */
    private val read: suspend () -> ResultData<BillingPaymentsResponse>,
    /** `BillingApi.portal`. */
    private val stripePageUrl: suspend () -> ResultData<String>,
) {
    private val _payments = MutableStateFlow<PaymentsUiState>(PaymentsUiState.Loading)
    val payments: StateFlow<PaymentsUiState> = _payments.asStateFlow()

    private val _stripePage = MutableStateFlow(StripePageState.IDLE)
    val stripePage: StateFlow<StripePageState> = _stripePage.asStateFlow()

    private var loading: Job? = null
    private var opening: Job? = null

    fun load() {
        loading?.cancel()
        _payments.value = PaymentsUiState.Loading
        loading = scope.launch {
            _payments.value = when (val result = read()) {
                is ResultData.Complete -> PaymentsUiState.Loaded(result.data.payments)
                else -> PaymentsUiState.LoadFailed
            }
        }
    }

    /** Asks for the Stripe page and hands its address to [open]. */
    fun openStripePage(open: (url: String) -> Unit) {
        if (opening?.isActive == true) return

        _stripePage.value = StripePageState.OPENING
        opening = scope.launch {
            val result = stripePageUrl()
            if (result is ResultData.Complete) {
                _stripePage.value = StripePageState.IDLE
                open(result.data)
            } else {
                _stripePage.value = StripePageState.FAILED
            }
        }
    }

    /** "Manage subscription" was closed: a page still on its way must not open the browser. */
    fun close() {
        loading?.cancel()
        opening?.cancel()
        _stripePage.value = StripePageState.IDLE
    }
}
