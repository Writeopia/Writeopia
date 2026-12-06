package io.writeopia.auth.paywall

import androidx.compose.ui.text.intl.LocaleList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.billing.BillingApi
import io.writeopia.billing.formatPrice
import io.writeopia.billing.suggestedPrice
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the paywall shows.
 *
 * @property checking Asking the backend whether the user is premium.
 * @property answered The backend answered at least once: until then, there is nothing to show.
 * @property premium The backend said the user is premium: the sign-in goes on.
 * @property monthlyPrice The price of the subscription in the user's currency, formatted, from
 * Stripe; null while unknown (or when it can't be read), so the price line is hidden.
 * @property failed The check failed: the user can only retry, never go through.
 * @property stillNotPremium A check asked by the user ("check again") found no subscription yet.
 * @property signOutFailed Signing out failed: the user is still signed in.
 */
data class PaywallState(
    val checking: Boolean = true,
    val answered: Boolean = false,
    val premium: Boolean = false,
    val monthlyPrice: String? = null,
    val failed: Boolean = false,
    val stillNotPremium: Boolean = false,
    val signOutFailed: Boolean = false,
)

/**
 * Shown right after signing in or signing up: asks the backend whether the user is premium. A
 * premium user goes on to the workspaces; the others are offered the subscription, the free
 * offline space, or signing out.
 */
class PaywallViewModel(
    private val authRepository: AuthRepository,
    private val authApi: AuthApi,
    private val billingApi: BillingApi,
    /** The languages of the device, most preferred first, such as "pt-BR": the server picks the currency from them. */
    private val languageTags: () -> List<String> = {
        LocaleList.current.localeList.map { it.toLanguageTag() }
    },
) : ViewModel() {

    private val _state = MutableStateFlow(PaywallState())
    val state: StateFlow<PaywallState> = _state.asStateFlow()

    private var checkJob: Job? = null

    init {
        check(requestedByUser = false)
        loadPrice()
    }

    /** The price in the currency of the user's country. Without it, the price line is hidden. */
    private fun loadPrice() {
        viewModelScope.launch {
            val prices = (billingApi.prices(languageTags()) as? ResultData.Complete)?.data ?: return@launch
            val price = prices.suggestedPrice() ?: return@launch

            _state.update { it.copy(monthlyPrice = formatPrice(price.monthlyAmountCents, price.currency)) }
        }
    }

    /** "I've subscribed, check again". */
    fun checkAgain() {
        check(requestedByUser = true)
    }

    private fun check(requestedByUser: Boolean) {
        if (checkJob?.isActive == true) return

        _state.update { it.copy(checking = true, failed = false, stillNotPremium = false) }

        checkJob = viewModelScope.launch {
            when (val result = authApi.subscription()) {
                is ResultData.Complete -> {
                    val subscription = result.data

                    if (subscription.premium) {
                        val user = authRepository.getUser()
                        if (user.tier != Tier.PREMIUM) {
                            authRepository.saveUser(user.copy(tier = Tier.PREMIUM), selected = true)
                        }
                    }

                    _state.update {
                        it.copy(
                            checking = false,
                            answered = true,
                            premium = subscription.premium,
                            stillNotPremium = requestedByUser && !subscription.premium,
                        )
                    }
                }

                else -> _state.update { it.copy(checking = false, failed = true) }
            }
        }
    }

    /**
     * Signs the online account out on this device, for the offline space or another account.
     */
    fun signOut(onFailed: () -> Unit = {}, onSignedOut: () -> Unit) {
        // A late answer of the check must not store anything for the account leaving.
        checkJob?.cancel()
        _state.update { it.copy(checking = false, signOutFailed = false) }

        viewModelScope.launch {
            authRepository.unselectAllWorkspaces()
            if (authRepository.logout() is ResultData.Complete) {
                onSignedOut()
            } else {
                _state.update { it.copy(signOutFailed = true) }
                onFailed()
            }
        }
    }
}
