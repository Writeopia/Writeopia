package io.writeopia.api.core.billing.appstore

import io.writeopia.api.core.billing.appstore.model.AppStoreConfig
import io.writeopia.api.core.billing.appstore.model.AppStoreEnvironment
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AppStoreConfigTest {

    private fun pem(curve: String = "secp256r1"): String {
        val key = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(curve)) }.generateKeyPair().private
        val body = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(key.encoded)
        return "-----BEGIN PRIVATE KEY-----\n$body\n-----END PRIVATE KEY-----"
    }

    @Test
    fun `without the key App Store billing is off`() {
        assertNull(AppStoreConfig.fromEnv { null })
        assertNull(AppStoreConfig.fromEnv(mapOf("APP_STORE_ISSUER_ID" to "i", "APP_STORE_KEY_ID" to "k")::get))
    }

    @Test
    fun `an unreadable or non P-256 key turns it off instead of failing billing`() {
        val env = mapOf("APP_STORE_ISSUER_ID" to "i", "APP_STORE_KEY_ID" to "k")
        assertNull(AppStoreConfig.fromEnv((env + ("APP_STORE_PRIVATE_KEY" to "garbage"))::get))
        assertNull(AppStoreConfig.fromEnv((env + ("APP_STORE_PRIVATE_KEY" to pem("secp384r1")))::get))
    }

    @Test
    fun `the defaults are the native app and its subscription, sandbox allowed`() {
        val config = assertNotNull(
            AppStoreConfig.fromEnv(
                mapOf(
                    "APP_STORE_ISSUER_ID" to "issuer",
                    "APP_STORE_KEY_ID" to "KEY",
                    // Secret Manager values may hold escaped newlines.
                    "APP_STORE_PRIVATE_KEY" to pem().replace("\n", "\\n"),
                )::get
            )
        )
        assertEquals("io.writeopia.WriteopiaNative", config.bundleId)
        assertEquals(setOf("writeopia_premium_monthly"), config.productIds)
        assertEquals(listOf(AppStoreEnvironment.PRODUCTION, AppStoreEnvironment.SANDBOX), config.environments)
    }

    @Test
    fun `the environment overrides the defaults`() {
        val config = assertNotNull(
            AppStoreConfig.fromEnv(
                mapOf(
                    "APP_STORE_ISSUER_ID" to "issuer",
                    "APP_STORE_KEY_ID" to "KEY",
                    "APP_STORE_PRIVATE_KEY" to pem(),
                    "APP_STORE_BUNDLE_ID" to "com.example",
                    "APP_STORE_PRODUCT_IDS" to " a, b ,",
                    "APP_STORE_ALLOW_SANDBOX" to "false",
                    "APP_STORE_API_BASE_URL" to "http://localhost:9000/",
                )::get
            )
        )
        assertEquals("com.example", config.bundleId)
        assertEquals(setOf("a", "b"), config.productIds)
        assertFalse(config.allowSandbox)
        assertEquals(listOf(AppStoreEnvironment.PRODUCTION), config.environments)
        assertEquals("http://localhost:9000", config.productionBaseUrl)
    }
}
