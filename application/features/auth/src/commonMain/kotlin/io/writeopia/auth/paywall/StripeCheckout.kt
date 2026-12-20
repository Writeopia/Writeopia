package io.writeopia.auth.paywall

/**
 * The paywall sells the subscription with Stripe Checkout, opened in the browser: the desktop app
 * only. Android sells it through Google Play ([rememberStoreBilling]), iOS may not link to an
 * outside payment, and the web is the React app's to sell.
 */
expect val paywallSellsWithStripe: Boolean
