package io.writeopia.api.core.billing.appstore

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.writeopia.api.core.billing.appstore.model.AppStoreConfig
import io.writeopia.api.core.billing.appstore.model.AppStoreEnvironment
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AppStoreApiTest {

    private val apple = FakeAppStore()

    @Test
    fun `the token is an ES256 JWT of our issuer, key and bundle for the App Store`() {
        val issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val token = AppStoreApi.token(apple.config, issuedAt)

        val jwt = JWT.require(Algorithm.ECDSA256(apple.publicKey, null)).build()
            .verify(token)
        assertEquals("ES256", jwt.algorithm)
        assertEquals("KEY123", jwt.keyId)
        assertEquals("JWT", jwt.type)
        assertEquals("issuer-test", jwt.issuer)
        assertEquals(listOf("appstoreconnect-v1"), jwt.audience)
        assertEquals(AppStoreConfig.DEFAULT_BUNDLE_ID, jwt.getClaim("bid").asString())
        assertEquals(issuedAt.plusSeconds(300), jwt.expiresAtAsInstant)
    }

    @Test
    fun `the request is authenticated and reads the subscription`() = runBlocking<Unit> {
        apple.put("1000", appAccountToken = "user-1", autoRenew = false, expiresAtMs = 42)

        val subscriptions = AppStoreApi.subscriptions(apple.client, apple.config, "1000")

        assertEquals("/inApps/v1/subscriptions/1000", apple.requests.single().url.encodedPath)
        assertEquals(true, apple.requests.single().headers["Authorization"]?.startsWith("Bearer "))
        val subscription = subscriptions.single()
        assertEquals("1000", subscription.originalTransactionId)
        assertEquals("ACTIVE", subscription.status)
        assertEquals(42L, subscription.expiresAtMs)
        assertEquals(false, subscription.autoRenew)
        assertEquals("user-1", subscription.appAccountToken)
        assertEquals(AppStoreEnvironment.PRODUCTION, subscription.environment)
    }

    @Test
    fun `a transaction no environment knows is not found`() = runBlocking<Unit> {
        assertFailsWith<AppStoreTransactionNotFoundException> {
            AppStoreApi.subscriptions(apple.client, apple.config, "missing")
        }
        assertEquals(2, apple.requests.size)
    }

    @Test
    fun `the payload of a JWS is read and anything else refused`() {
        val payload = AppleJws.payload("e30." + Base64.getUrlEncoder().withoutPadding().encodeToString("""{"a":"b"}""".toByteArray()) + ".x")
        assertEquals("b", payload.string("a"))
        assertFailsWith<IllegalArgumentException> { AppleJws.payload("one.part") }
        assertFailsWith<IllegalArgumentException> { AppleJws.payload("a.!!!.c") }
    }

    @Test
    fun `a notification names its transaction and environment`() {
        val notification = AppStoreNotification.parse(
            FakeAppStore.notification("DID_RENEW", "2000", environment = AppStoreEnvironment.SANDBOX),
        )
        assertEquals("DID_RENEW", notification.type)
        assertEquals("2000", notification.transactionId)
        assertEquals(AppStoreEnvironment.SANDBOX, notification.environment)
        assertEquals(AppStoreConfig.DEFAULT_BUNDLE_ID, notification.bundleId)

        val test = AppStoreNotification.parse(FakeAppStore.notification("TEST", null))
        assertEquals(true, test.isTest)
        assertNull(test.transactionId)
    }
}
