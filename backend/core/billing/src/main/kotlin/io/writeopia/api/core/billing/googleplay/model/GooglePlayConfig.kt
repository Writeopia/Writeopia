package io.writeopia.api.core.billing.googleplay.model

/**
 * Where billing finds the app on Google Play. Nothing here is secret: the calls are made as the
 * service account of the billing service, which the Play Console lets manage orders and
 * subscriptions.
 *
 * @property packageName The application id of the Android app, `GOOGLE_PLAY_PACKAGE_NAME`.
 * @property productIds The subscriptions the app sells, `GOOGLE_PLAY_PRODUCT_IDS` (comma separated):
 * the products of `GooglePlayProducts` in the app.
 * @property apiBaseUrl The Google Play Developer API, `GOOGLE_PLAY_API_BASE_URL` (a fake in local checks).
 */
data class GooglePlayConfig(
    val packageName: String = DEFAULT_PACKAGE_NAME,
    val productIds: Set<String> = setOf(DEFAULT_PRODUCT_ID),
    val apiBaseUrl: String = DEFAULT_API_BASE_URL,
) {
    companion object {
        const val DEFAULT_PACKAGE_NAME = "io.writeopia"
        const val DEFAULT_PRODUCT_ID = "writeopia_premium"
        const val DEFAULT_API_BASE_URL = "https://androidpublisher.googleapis.com"

        fun fromEnv(env: (String) -> String? = System::getenv): GooglePlayConfig {
            fun read(name: String) = env(name)?.trim()?.takeIf { it.isNotEmpty() }

            return GooglePlayConfig(
                packageName = read("GOOGLE_PLAY_PACKAGE_NAME") ?: DEFAULT_PACKAGE_NAME,
                productIds = read("GOOGLE_PLAY_PRODUCT_IDS")
                    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
                    ?.takeIf { it.isNotEmpty() }
                    ?: setOf(DEFAULT_PRODUCT_ID),
                apiBaseUrl = read("GOOGLE_PLAY_API_BASE_URL")?.trimEnd('/') ?: DEFAULT_API_BASE_URL,
            )
        }
    }
}
