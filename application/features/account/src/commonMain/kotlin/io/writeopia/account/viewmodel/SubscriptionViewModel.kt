package io.writeopia.account.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.response.BillingPaymentsResponse
import io.writeopia.sdk.serialization.response.BillingSubscriptionResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the account settings show about the subscription. */
sealed interface SubscriptionUiState {
    /** Not signed in, or no subscription pays (free, or premium given by hand): nothing shown. */
    data object Hidden : SubscriptionUiState

    data object Loading : SubscriptionUiState

    /** The subscription could not be read: the person can try again. */
    data object LoadFailed : SubscriptionUiState

    /**
     * @property cancelling The cancellation was sent and has no answer yet.
     * @property cancelFailed The last cancellation failed.
     */
    data class Shown(
        val subscription: BillingSubscriptionResponse,
        val cancelling: Boolean = false,
        val cancelFailed: Boolean = false,
    ) : SubscriptionUiState {
        /** Paid with Stripe and still renewing: the app can cancel it. */
        val canCancel: Boolean
            get() = subscription.source == BillingSubscriptionResponse.STRIPE && subscription.renews

        val paidWithGooglePlay: Boolean
            get() = subscription.source == BillingSubscriptionResponse.GOOGLE_PLAY

        /** Bought in the native iOS/macOS app: cancelled in the App Store. */
        val paidWithAppStore: Boolean
            get() = subscription.source == BillingSubscriptionResponse.APP_STORE
    }
}

/**
 * The subscription in the account settings: who pays it and when it ends, and the cancellation of
 * a Stripe one (it stops renewing; premium stays until the end of the period paid for). A Google
 * Play subscription is cancelled in Google Play.
 */
class SubscriptionController(
    private val scope: CoroutineScope,
    /** `BillingApi.subscription`, with the device languages and time zone. */
    private val read: suspend () -> ResultData<BillingSubscriptionResponse>,
    /** `BillingApi.cancelSubscription`, the same way. */
    private val cancel: suspend () -> ResultData<BillingSubscriptionResponse>,
) {
    private val _state = MutableStateFlow<SubscriptionUiState>(SubscriptionUiState.Hidden)
    val state: StateFlow<SubscriptionUiState> = _state.asStateFlow()

    private var loading: Job? = null
    private var cancelling: Job? = null

    /**
     * Reads the subscription when signed in; hides it otherwise. Skipped while a cancellation is
     * on its way (the settings closed and opened again meanwhile): its answer is newer than any
     * read started now, which could still see the subscription renewing.
     */
    fun load(signedIn: Boolean) {
        if (signedIn && cancelling?.isActive == true) return
        loading?.cancel()
        if (!signedIn) {
            _state.value = SubscriptionUiState.Hidden
            return
        }

        _state.value = SubscriptionUiState.Loading
        loading = scope.launch {
            _state.value = when (val result = read()) {
                is ResultData.Complete -> shown(result.data)
                else -> SubscriptionUiState.LoadFailed
            }
        }
    }

    /**
     * Reads the subscription shown again, back from the page of Stripe or Google Play where it may
     * have changed. What is shown stays meanwhile, and stays if it can't be read.
     */
    fun refresh() {
        if (_state.value !is SubscriptionUiState.Shown || cancelling?.isActive == true) return
        loading?.cancel()
        loading = scope.launch {
            val result = read()
            if (result is ResultData.Complete) _state.value = shown(result.data)
        }
    }

    fun cancelSubscription() {
        val current = _state.value as? SubscriptionUiState.Shown ?: return
        if (current.cancelling || !current.canCancel) return

        // A read on its way could still see the subscription renewing.
        loading?.cancel()
        _state.value = current.copy(cancelling = true, cancelFailed = false)
        cancelling = scope.launch {
            val result = cancel()
            _state.update { state ->
                when {
                    result is ResultData.Complete -> shown(result.data)
                    state is SubscriptionUiState.Shown -> state.copy(cancelling = false, cancelFailed = true)
                    else -> state
                }
            }
        }
    }

    /** Clears the failure of the last cancellation, when its dialog is closed. */
    fun dismissCancelFailure() {
        _state.update { state ->
            if (state is SubscriptionUiState.Shown) state.copy(cancelFailed = false) else state
        }
    }

    private fun shown(subscription: BillingSubscriptionResponse): SubscriptionUiState =
        if (subscription.source == null) SubscriptionUiState.Hidden else SubscriptionUiState.Shown(subscription)
}

class SubscriptionViewModel(
    read: suspend () -> ResultData<BillingSubscriptionResponse>,
    cancel: suspend () -> ResultData<BillingSubscriptionResponse>,
    readPayments: suspend () -> ResultData<BillingPaymentsResponse>,
    stripePageUrl: suspend () -> ResultData<String>,
) : ViewModel() {
    private val controller = SubscriptionController(viewModelScope, read, cancel)

    /** The payments and the Stripe page of "Manage subscription". */
    val payments = PaymentsController(viewModelScope, readPayments, stripePageUrl)

    val state: StateFlow<SubscriptionUiState> = controller.state

    fun load(signedIn: Boolean) = controller.load(signedIn)

    fun refresh() = controller.refresh()

    fun cancelSubscription() = controller.cancelSubscription()

    fun dismissCancelFailure() = controller.dismissCancelFailure()
}
