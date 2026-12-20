package io.writeopia.api.core.auth.service.apple

import com.auth0.jwk.JwkProvider
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.interfaces.Claim
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Parameters
import io.ktor.http.isSuccess
import io.writeopia.api.core.auth.models.AppleIdentity
import io.writeopia.api.core.auth.models.AppleTokenException
import io.writeopia.api.core.auth.service.external.SigningKeySet
import io.writeopia.connection.logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.KeyFactory
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import java.util.Base64

private const val APPLE_ISSUER = "https://appleid.apple.com"
private const val APPLE_JWKS_URL = "https://appleid.apple.com/auth/keys"

/** Verifies a Sign in with Apple identity token and extracts the claims we need. */
interface AppleTokenVerifier {
    /** @throws AppleTokenException when the token is not a valid Apple identity token for one of our clients. */
    suspend fun verify(identityToken: String): AppleIdentity
}

/**
 * Verifies the RS256 signature against Apple's published keys, then checks issuer, audience and
 * expiry. The keys are kept ([SigningKeySet]), so the network is only hit on key rotation.
 */
class AppleJwksTokenVerifier(
    private val allowedAudiences: List<String>,
    private val jwkProvider: JwkProvider = SigningKeySet(APPLE_JWKS_URL),
) : AppleTokenVerifier {

    override suspend fun verify(identityToken: String): AppleIdentity = withContext(Dispatchers.IO) {
        try {
            val keyId = JWT.decode(identityToken).keyId ?: throw AppleTokenException("Identity token has no key id")
            val publicKey = jwkProvider.get(keyId).publicKey as? RSAPublicKey
                ?: throw AppleTokenException("Apple key $keyId is not an RSA key")

            val jwt = JWT.require(Algorithm.RSA256(publicKey, null))
                .withIssuer(APPLE_ISSUER)
                .withAnyOfAudience(*allowedAudiences.toTypedArray())
                .acceptLeeway(60)
                .build()
                .verify(identityToken)

            val subject = jwt.subject?.takeIf { it.isNotBlank() }
                ?: throw AppleTokenException("Identity token has no subject")

            AppleIdentity(
                subject = subject,
                email = jwt.getClaim("email").asString()?.trim()?.takeIf { it.isNotEmpty() },
                emailVerified = jwt.getClaim("email_verified").asLenientBoolean(),
                isPrivateEmail = jwt.getClaim("is_private_email").asLenientBoolean(),
                audience = jwt.audience.firstOrNull() ?: "",
                nonce = jwt.getClaim("nonce").asString()?.takeIf { it.isNotBlank() },
            )
        } catch (e: AppleTokenException) {
            throw e
        } catch (e: Exception) {
            throw AppleTokenException("Invalid Apple identity token: ${e.message}", e)
        }
    }

    /** Apple sends some booleans as the strings "true" / "false". */
    private fun Claim.asLenientBoolean(): Boolean = asBoolean() ?: asString()?.toBoolean() ?: false
}

/**
 * Apple's token endpoints, which need a client secret signed with the Sign in with Apple key: the
 * one-time authorization code is exchanged for a refresh token, which is revoked when the account
 * is deleted (App Store Review Guideline 5.1.1(v)).
 */
interface AppleAuthorizationClient {
    /** False when no key is configured: codes are then not exchanged and nothing can be revoked. */
    val isConfigured: Boolean

    /** @return Apple's refresh token for this authorization and whose it is. @throws AppleTokenException on any failure. */
    suspend fun exchange(code: String, clientId: String): AppleGrant

    /** @throws AppleTokenException when Apple does not confirm the revocation. */
    suspend fun revoke(refreshToken: String, clientId: String)
}

/**
 * What a code exchange gives: Apple's refresh token, and the subject of the ID token Apple sent
 * with it, so the token is only ever stored for the Apple ID it belongs to.
 */
data class AppleGrant(val refreshToken: String, val subject: String)

object NotConfiguredAppleAuthorization : AppleAuthorizationClient {
    override val isConfigured = false

    override suspend fun exchange(code: String, clientId: String): AppleGrant =
        throw AppleTokenException("Sign in with Apple key is not configured")

    override suspend fun revoke(refreshToken: String, clientId: String) =
        throw AppleTokenException("Sign in with Apple key is not configured")
}

/**
 * [redirectUris] holds the Return URL of each web client (a Services ID): Apple refuses the code
 * of a web sign-in exchanged without the redirect URI it was issued for. Native codes have none.
 */
class AppleHttpAuthorizationClient(
    private val teamId: String,
    private val keyId: String,
    private val privateKey: ECPrivateKey,
    private val redirectUris: Map<String, String> = emptyMap(),
    private val client: HttpClient = HttpClient(),
    private val baseUrl: String = APPLE_ISSUER,
    private val now: () -> Instant = Instant::now,
) : AppleAuthorizationClient {

    constructor(teamId: String, keyId: String, privateKeyPem: String, redirectUris: Map<String, String> = emptyMap()) :
        this(teamId, keyId, parsePrivateKey(privateKeyPem), redirectUris)

    override val isConfigured = true

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun exchange(code: String, clientId: String): AppleGrant {
        val body = post(
            "/auth/token",
            Parameters.build {
                append("client_id", clientId)
                append("client_secret", clientSecret(clientId))
                append("code", code)
                append("grant_type", "authorization_code")
                redirectUris[clientId]?.let { append("redirect_uri", it) }
            },
            "code exchange",
        )

        val response = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        fun field(name: String) = response?.get(name)?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }

        val refreshToken = field("refresh_token") ?: throw AppleTokenException("Apple token response has no refresh_token")
        val idToken = field("id_token") ?: throw AppleTokenException("Apple token response has no id_token")
        // Straight from Apple over TLS, in answer to our signed request: its claims are read, not
        // verified again (OpenID Connect Core 3.1.3.7).
        val claims = try {
            JWT.decode(idToken)
        } catch (e: Exception) {
            throw AppleTokenException("Apple token response has an unreadable id_token", e)
        }
        if (claims.issuer != APPLE_ISSUER || clientId !in claims.audience.orEmpty()) {
            throw AppleTokenException("Apple token response is for another issuer or client")
        }
        val subject = claims.subject?.takeIf { it.isNotBlank() }
            ?: throw AppleTokenException("Apple token response has no subject")
        return AppleGrant(refreshToken, subject)
    }

    override suspend fun revoke(refreshToken: String, clientId: String) {
        post(
            "/auth/revoke",
            Parameters.build {
                append("client_id", clientId)
                append("client_secret", clientSecret(clientId))
                append("token", refreshToken)
                append("token_type_hint", "refresh_token")
            },
            "revocation",
        )
    }

    private suspend fun post(path: String, form: Parameters, what: String): String {
        val response = try {
            client.submitForm(url = baseUrl + path, formParameters = form)
        } catch (e: Exception) {
            throw AppleTokenException("Could not reach Apple for the $what: ${e.message}", e)
        }

        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            // Apple answers {"error": "invalid_grant"} and the like; nothing secret in it.
            val error = runCatching {
                json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content
            }.getOrNull()
            logger.warn("Apple $what failed with ${response.status}: ${error ?: "no error code"}")
            throw AppleTokenException("Apple $what failed: ${error ?: response.status}")
        }
        return body
    }

    /** The client secret Apple asks for: an ES256 JWT signed with our key, valid five minutes. */
    internal fun clientSecret(clientId: String): String = try {
        val issuedAt = now()
        JWT.create()
            .withKeyId(keyId)
            .withIssuer(teamId)
            .withIssuedAt(issuedAt)
            .withExpiresAt(issuedAt.plusSeconds(300))
            .withAudience(APPLE_ISSUER)
            .withSubject(clientId)
            .sign(Algorithm.ECDSA256(null, privateKey))
    } catch (e: Exception) {
        // Whatever goes wrong signing is Apple's request failing, never a 500 of the sign-in.
        throw AppleTokenException("Could not sign the Apple client secret: ${e.message}", e)
    }

    companion object {
        /** The PKCS#8 PEM of a `.p8` key; escaped newlines (`\n`) of an env var are accepted. */
        fun parsePrivateKey(pem: String): ECPrivateKey {
            val content = pem
                .replace("\\n", "\n")
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("\\s".toRegex(), "")
            val spec = PKCS8EncodedKeySpec(Base64.getDecoder().decode(content))
            val key = KeyFactory.getInstance("EC").generatePrivate(spec) as ECPrivateKey
            // ES256 signs with P-256 only, as Sign in with Apple keys are: any other curve fails
            // here, at startup, rather than at every sign-in.
            require(key.params.curve.field.fieldSize == 256 && key.params.order.bitLength() == 256) {
                "The Sign in with Apple key is not a P-256 key"
            }
            return key
        }
    }
}
