package io.writeopia.api.core.billing

/**
 * How the billing service talks to Stripe. Set by the environment of the service; the secrets come
 * from Secret Manager.
 *
 * @property secretKey The Stripe API key (`sk_test_…` or `sk_live_…`), `STRIPE_SECRET_KEY`.
 * @property webhookSecret The signing secret of the webhook endpoint (`whsec_…`),
 * `STRIPE_WEBHOOK_SECRET`.
 * @property priceId The monthly recurring price of the subscription (`price_…`), `STRIPE_PRICE_ID`.
 * @property returnUrl The paywall of the webapp, where Stripe sends the user back,
 * `BILLING_RETURN_URL`.
 */
data class BillingConfig(
    val secretKey: String,
    val webhookSecret: String,
    val priceId: String,
    val returnUrl: String = DEFAULT_RETURN_URL,
) {
    /** Where Checkout sends the user once they paid: the paywall waits for the webhook there. */
    val successUrl: String get() = withCheckout("success")

    /** Where Checkout sends the user who gave up. */
    val cancelUrl: String get() = withCheckout("cancel")

    /** [returnUrl] with `checkout=[value]`, keeping its other query parameters and its fragment. */
    private fun withCheckout(value: String): String {
        val uri = java.net.URI(returnUrl)
        val query = uri.rawQuery.orEmpty().split('&')
            .filter { it.isNotEmpty() && it.substringBefore('=') != "checkout" } + "checkout=$value"
        val base = returnUrl.substringBefore('#').substringBefore('?')
        val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()

        return "$base?${query.joinToString("&")}$fragment"
    }

    override fun toString(): String =
        "BillingConfig(priceId=$priceId, returnUrl=$returnUrl, secrets=<hidden>)"

    companion object {
        const val DEFAULT_RETURN_URL = "https://app.writeopia.io/subscribe"

        /** Throws [IllegalStateException] naming the variables that are missing. */
        fun fromEnv(env: (String) -> String? = System::getenv): BillingConfig {
            fun read(name: String) = env(name)?.trim()?.takeIf { it.isNotEmpty() }

            val required = listOf("STRIPE_SECRET_KEY", "STRIPE_WEBHOOK_SECRET", "STRIPE_PRICE_ID")
            val missing = required.filter { read(it) == null }
            check(missing.isEmpty()) { "Billing is not configured, missing: ${missing.joinToString()}" }

            return BillingConfig(
                secretKey = read("STRIPE_SECRET_KEY")!!,
                webhookSecret = read("STRIPE_WEBHOOK_SECRET")!!,
                priceId = read("STRIPE_PRICE_ID")!!,
                returnUrl = read("BILLING_RETURN_URL")?.trimEnd('/') ?: DEFAULT_RETURN_URL,
            )
        }
    }
}
