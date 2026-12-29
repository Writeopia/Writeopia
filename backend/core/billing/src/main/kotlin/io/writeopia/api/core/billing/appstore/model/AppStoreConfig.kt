package io.writeopia.api.core.billing.appstore.model

import org.slf4j.LoggerFactory
import java.security.KeyFactory
import java.security.interfaces.ECPrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/**
 * Where billing finds the native iOS/macOS app on the App Store, and the In-App Purchase key it
 * calls the App Store Server API with (App Store Connect → Users and Access → Integrations →
 * In-App Purchase).
 *
 * @property issuerId `APP_STORE_ISSUER_ID`.
 * @property keyId `APP_STORE_KEY_ID`.
 * @property privateKey The `.p8` key, `APP_STORE_PRIVATE_KEY` (a secret).
 * @property bundleId The app, `APP_STORE_BUNDLE_ID`: the same for iOS and macOS.
 * @property productIds The subscriptions the app sells, `APP_STORE_PRODUCT_IDS` (comma separated):
 * `AppStoreProducts` of the app.
 * @property allowSandbox Whether a transaction production doesn't know is looked for in the
 * sandbox, `APP_STORE_ALLOW_SANDBOX`: TestFlight and App Review buy there.
 * @property productionBaseUrl `APP_STORE_API_BASE_URL` (a fake in local checks).
 * @property sandboxBaseUrl `APP_STORE_SANDBOX_API_BASE_URL`.
 */
data class AppStoreConfig(
    val issuerId: String,
    val keyId: String,
    val privateKey: ECPrivateKey,
    val bundleId: String = DEFAULT_BUNDLE_ID,
    val productIds: Set<String> = setOf(DEFAULT_PRODUCT_ID),
    val allowSandbox: Boolean = true,
    val productionBaseUrl: String = PRODUCTION_API_BASE_URL,
    val sandboxBaseUrl: String = SANDBOX_API_BASE_URL,
) {
    fun baseUrl(environment: AppStoreEnvironment): String = when (environment) {
        AppStoreEnvironment.PRODUCTION -> productionBaseUrl
        AppStoreEnvironment.SANDBOX -> sandboxBaseUrl
    }

    /** Where to look for a transaction whose environment isn't known: production first. */
    val environments: List<AppStoreEnvironment>
        get() = if (allowSandbox) AppStoreEnvironment.entries else listOf(AppStoreEnvironment.PRODUCTION)

    override fun toString(): String = "AppStoreConfig(issuerId=$issuerId, keyId=$keyId, bundleId=$bundleId, productIds=$productIds)"

    companion object {
        private val logger = LoggerFactory.getLogger(AppStoreConfig::class.java)

        const val DEFAULT_BUNDLE_ID = "io.writeopia.WriteopiaNative"
        const val DEFAULT_PRODUCT_ID = "writeopia_premium_monthly"
        const val PRODUCTION_API_BASE_URL = "https://api.storekit.itunes.apple.com"
        const val SANDBOX_API_BASE_URL = "https://api.storekit-sandbox.itunes.apple.com"

        /**
         * Null, and App Store billing off (its routes answer 503), without the issuer, the key id
         * or a readable key: the rest of billing works without it.
         */
        fun fromEnv(env: (String) -> String? = System::getenv): AppStoreConfig? {
            fun read(name: String) = env(name)?.trim()?.takeIf { it.isNotEmpty() }

            val issuerId = read("APP_STORE_ISSUER_ID")
            val keyId = read("APP_STORE_KEY_ID")
            val pem = read("APP_STORE_PRIVATE_KEY")
            if (issuerId == null || keyId == null || pem == null) {
                logger.info("App Store billing is off: no In-App Purchase key")
                return null
            }

            val key = try {
                parsePrivateKey(pem)
            } catch (e: Exception) {
                logger.error("App Store billing is off: APP_STORE_PRIVATE_KEY is not a P-256 PKCS#8 key", e)
                return null
            }

            return AppStoreConfig(
                issuerId = issuerId,
                keyId = keyId,
                privateKey = key,
                bundleId = read("APP_STORE_BUNDLE_ID") ?: DEFAULT_BUNDLE_ID,
                productIds = read("APP_STORE_PRODUCT_IDS")
                    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
                    ?.takeIf { it.isNotEmpty() }
                    ?: setOf(DEFAULT_PRODUCT_ID),
                allowSandbox = read("APP_STORE_ALLOW_SANDBOX")?.toBooleanStrictOrNull() ?: true,
                productionBaseUrl = read("APP_STORE_API_BASE_URL")?.trimEnd('/') ?: PRODUCTION_API_BASE_URL,
                sandboxBaseUrl = read("APP_STORE_SANDBOX_API_BASE_URL")?.trimEnd('/') ?: SANDBOX_API_BASE_URL,
            )
        }

        /** The PKCS#8 PEM of a `.p8` key; escaped newlines (`\n`) of an env var are accepted. */
        fun parsePrivateKey(pem: String): ECPrivateKey {
            val content = pem
                .replace("\\n", "\n")
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("\\s".toRegex(), "")
            val spec = PKCS8EncodedKeySpec(Base64.getDecoder().decode(content))
            val key = KeyFactory.getInstance("EC").generatePrivate(spec) as ECPrivateKey
            require(key.params.curve.field.fieldSize == 256 && key.params.order.bitLength() == 256) {
                "The In-App Purchase key is not a P-256 key"
            }
            return key
        }
    }
}

/** The two App Store environments, with the names Apple writes in its payloads. */
enum class AppStoreEnvironment(val appleName: String) {
    PRODUCTION("Production"),
    SANDBOX("Sandbox"),
    ;

    companion object {
        fun fromApple(name: String?): AppStoreEnvironment? = entries.firstOrNull { it.appleName.equals(name, ignoreCase = true) }
    }
}
