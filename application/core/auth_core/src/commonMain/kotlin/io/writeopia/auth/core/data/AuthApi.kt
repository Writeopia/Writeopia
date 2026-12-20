package io.writeopia.auth.core.data

import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import io.ktor.client.call.body
import io.ktor.client.statement.bodyAsText
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.data.auth.AuthResponse
import io.writeopia.sdk.serialization.data.auth.DeleteAccountResponse
import io.writeopia.sdk.serialization.data.auth.EmailConfirmRequest
import io.writeopia.sdk.serialization.data.auth.EmailConfirmResponse
import io.writeopia.sdk.serialization.data.auth.EmailResendRequest
import io.writeopia.sdk.serialization.data.auth.ForgotPasswordRequest
import io.writeopia.sdk.serialization.data.auth.ForgotPasswordResponse
import io.writeopia.sdk.serialization.data.auth.AppleLoginRequest
import io.writeopia.sdk.serialization.data.auth.AppleSignUpRequiredResponse
import io.writeopia.sdk.serialization.data.auth.GoogleLoginRequest
import io.writeopia.sdk.serialization.data.auth.GoogleSignUpRequiredResponse
import io.writeopia.sdk.serialization.data.auth.LoginRequest
import io.writeopia.sdk.serialization.data.auth.ManageUserRequest
import io.writeopia.sdk.serialization.data.auth.PasswordResetWithCodeRequest
import io.writeopia.sdk.serialization.data.auth.PasswordVerifyCodeRequest
import io.writeopia.sdk.serialization.data.auth.RegisterRequest
import io.writeopia.sdk.serialization.data.auth.RefreshTokenRequest
import io.writeopia.sdk.serialization.data.auth.RegisterResponse
import io.writeopia.sdk.serialization.data.auth.TokenRefreshResponse
import io.writeopia.sdk.serialization.data.auth.UsernameAvailabilityResponse
import io.writeopia.sdk.serialization.data.WriteopiaUserApi
import io.writeopia.sdk.serialization.data.auth.ResetPasswordRequest
import io.writeopia.sdk.serialization.response.LegalDocumentResponse
import io.writeopia.sdk.serialization.response.SubscriptionResponse
import io.writeopia.app.endpoints.EndPoints

class AuthApi(
    private val clientProvider: () -> HttpClient,
    private val baseUrl: String
) {
    constructor(client: HttpClient, baseUrl: String) : this({ client }, baseUrl)

    private val client: HttpClient get() = clientProvider()

    suspend fun login(identifier: String, password: String): ResultData<AuthResponse> = try {
        val httpResponse = client.post("$baseUrl/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(identifier, password))
        }

        if (httpResponse.status == HttpStatusCode.Forbidden) {
            ResultData.Error(AccountDeletionPendingException())
        } else {
            ResultData.Complete(httpResponse.body<AuthResponse>())
        }
    } catch (e: Exception) {
        println("login error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    /**
     * Web-specific login that uses HttpOnly cookies for token storage.
     * The backend sets the tokens in HttpOnly cookies instead of returning them in the response body.
     */
    suspend fun loginWeb(identifier: String, password: String): ResultData<AuthResponse> = try {
        val httpResponse = client.post("$baseUrl/api/auth/login/web") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(identifier, password))
        }

        if (httpResponse.status == HttpStatusCode.Forbidden) {
            ResultData.Error(AccountDeletionPendingException())
        } else {
            ResultData.Complete(httpResponse.body<AuthResponse>())
        }
    } catch (e: Exception) {
        println("loginWeb error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    /**
     * First step of sign-up: emails a verification code to [email]. The response is the same
     * whether or not the email is already registered.
     */
    suspend fun sendRegisterCode(email: String): ResultData<Boolean> = try {
        val response = client.post("$baseUrl/api/auth/register/email/send") {
            contentType(ContentType.Application.Json)
            setBody(EmailResendRequest(email))
        }

        if (response.status.isSuccess()) {
            ResultData.Complete(true)
        } else {
            val errorResponse = response.body<EmailConfirmResponse>()
            ResultData.Error(Exception(errorResponse.message ?: "Failed to send verification code"))
        }
    } catch (e: Exception) {
        println("sendRegisterCode error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    /**
     * Second step of sign-up: checks the code sent by [sendRegisterCode]. The code is not
     * consumed, it must be sent again with [register].
     */
    suspend fun verifyRegisterCode(email: String, code: String): ResultData<Boolean> = try {
        val response = client.post("$baseUrl/api/auth/register/email/verify") {
            contentType(ContentType.Application.Json)
            setBody(EmailConfirmRequest(email, code))
        }

        if (response.status.isSuccess()) {
            ResultData.Complete(true)
        } else {
            val errorResponse = response.body<EmailConfirmResponse>()
            ResultData.Error(Exception(errorResponse.message ?: "Invalid code"))
        }
    } catch (e: Exception) {
        println("verifyRegisterCode error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    /**
     * Whether a new account can use [username]. Complete(false) means it is taken.
     */
    suspend fun isUsernameAvailable(username: String): ResultData<Boolean> = try {
        val response = client.get("$baseUrl/api/auth/username/available") {
            parameter("username", username)
        }

        if (response.status.isSuccess()) {
            ResultData.Complete(response.body<UsernameAvailabilityResponse>().available)
        } else {
            ResultData.Error(Exception(response.bodyAsText().ifBlank { "Invalid username" }))
        }
    } catch (e: Exception) {
        println("isUsernameAvailable error: ${e.message}")
        ResultData.Error(e)
    }

    /**
     * Whether the signed-in user is premium. Asked right after signing in or signing up: a user
     * who is not premium sees the paywall.
     */
    suspend fun subscription(): ResultData<SubscriptionResponse> = try {
        val response = client.get("$baseUrl/${EndPoints.subscription()}")

        if (response.status.isSuccess()) {
            ResultData.Complete(response.body<SubscriptionResponse>())
        } else {
            ResultData.Error(Exception("Subscription unavailable: ${response.status}"))
        }
    } catch (e: Exception) {
        println("subscription error: ${e.message}")
        ResultData.Error(e)
    }

    /**
     * The Terms of Service (`terms`) or Privacy Policy (`privacy`). Public and cached by the CDN.
     */
    suspend fun legalDocument(type: String): ResultData<LegalDocumentResponse> = try {
        val response = client.get("$baseUrl/api/${EndPoints.legalDocument(type)}")

        if (response.status.isSuccess()) {
            ResultData.Complete(response.body<LegalDocumentResponse>())
        } else {
            ResultData.Error(Exception("Legal document $type unavailable: ${response.status}"))
        }
    } catch (e: Exception) {
        println("legalDocument error: ${e.message}")
        ResultData.Error(e)
    }

    /**
     * Signs in with a Google credential (an ID token or an OAuth authorization code). The backend
     * verifies it with Google and answers with Writeopia's own tokens. A Google account with no
     * Writeopia account answers [GoogleSignUpRequiredException]; sent again with a username and
     * the legal version, it creates the account ([UsernameTakenException] when that name is taken).
     */
    suspend fun loginWithGoogle(request: GoogleLoginRequest): ResultData<AuthResponse> =
        postGoogleLogin("$baseUrl/api/auth/login/google", request)

    /**
     * Web variant of [loginWithGoogle]: the backend stores the tokens in HttpOnly cookies and
     * returns them as null in the body.
     */
    suspend fun loginWithGoogleWeb(request: GoogleLoginRequest): ResultData<AuthResponse> =
        postGoogleLogin("$baseUrl/api/auth/login/google/web", request)

    private suspend fun postGoogleLogin(url: String, request: GoogleLoginRequest): ResultData<AuthResponse> = try {
        val httpResponse = client.post(url) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }

        when {
            httpResponse.status == HttpStatusCode.Forbidden ->
                ResultData.Error(AccountDeletionPendingException())

            httpResponse.status == HttpStatusCode.UnprocessableEntity ->
                ResultData.Error(GoogleSignUpRequiredException(httpResponse.body<GoogleSignUpRequiredResponse>()))

            httpResponse.status == HttpStatusCode.Conflict && request.username != null ->
                ResultData.Error(UsernameTakenException())

            httpResponse.status.isSuccess() ->
                ResultData.Complete(httpResponse.body<AuthResponse>())

            else -> {
                val message = httpResponse.bodyAsText()
                ResultData.Error(Exception(message.ifBlank { "Google login failed" }))
            }
        }
    } catch (e: Exception) {
        println("loginWithGoogle error: ${e.message}")
        ResultData.Error(e)
    }

    /**
     * Signs in with Apple from Android and the desktop, which get Apple's answer through the
     * backend's relay: the identity token, the one-time code, the raw nonce and, on the first
     * authorization only, the name. An Apple ID with no Writeopia account answers
     * [AppleSignUpRequiredException]; sent again with its sign-up token, a username and the legal
     * version, it creates the account ([UsernameTakenException] when that name is taken).
     */
    suspend fun loginWithApple(request: AppleLoginRequest): ResultData<AuthResponse> = try {
        val httpResponse = client.post("$baseUrl/api/auth/login/apple") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }

        when {
            httpResponse.status == HttpStatusCode.Forbidden ->
                ResultData.Error(AccountDeletionPendingException())

            httpResponse.status == HttpStatusCode.UnprocessableEntity ->
                ResultData.Error(AppleSignUpRequiredException(httpResponse.body<AppleSignUpRequiredResponse>()))

            httpResponse.status == HttpStatusCode.Conflict && request.username != null ->
                ResultData.Error(UsernameTakenException())

            httpResponse.status.isSuccess() ->
                ResultData.Complete(httpResponse.body<AuthResponse>())

            else -> {
                val message = httpResponse.bodyAsText()
                ResultData.Error(Exception(message.ifBlank { "Apple login failed" }))
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        println("loginWithApple error: ${e.message}")
        ResultData.Error(e)
    }

    suspend fun register(
        name: String,
        email: String,
        workspaceName: String,
        password: String,
        username: String,
        verificationCode: String,
        acceptedLegalVersion: String,
    ): ResultData<RegisterResponse> = try {
        val response = client.post("$baseUrl/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                RegisterRequest(
                    name = name,
                    email = email,
                    username = username,
                    workspaceName = workspaceName,
                    password = password,
                    verificationCode = verificationCode,
                    acceptedLegalVersion = acceptedLegalVersion,
                )
            )
        }

        if (response.status.isSuccess()) {
            return ResultData.Complete(response.body<RegisterResponse>())
        }

        val errorMessage = response.bodyAsText()
        ResultData.Error(Exception(errorMessage.ifBlank { "Registration failed" }))
    } catch (e: Exception) {
        e.printStackTrace()
        ResultData.Error(e)
    }

    suspend fun resetPassword(newPassword: String): ResultData<Unit> = try {
        val response = client.put("$baseUrl/api/auth/password/reset") {
            contentType(ContentType.Application.Json)
            setBody(ResetPasswordRequest(newPassword))
        }

        if (response.status.isSuccess()) {
            ResultData.Complete(Unit)
        } else {
            ResultData.Error()
        }
    } catch (e: Exception) {
        e.printStackTrace()
        ResultData.Error(e)
    }

    suspend fun deleteAccount(): ResultData<Boolean> = try {
        val response = client.delete("$baseUrl/api/auth/account")
            .body<DeleteAccountResponse>()

        ResultData.Complete(response.deleted)
    } catch (e: Exception) {
        ResultData.Error(e)
    }

    suspend fun enableUser(email: String, adminKey: String): ResultData<Unit> = try {
        val response = client.post("$baseUrl/api/auth/admin/enable-user") {
            contentType(ContentType.Application.Json)
            header("X-Admin-Key", adminKey)
            setBody(ManageUserRequest(email))
        }

        if (response.status.isSuccess()) {
            ResultData.Complete(Unit)
        } else {
            ResultData.Error()
        }
    } catch (e: Exception) {
        println("enableUser error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    suspend fun confirmEmail(email: String, code: String): ResultData<AuthResponse> = try {
        val response = client.post("$baseUrl/api/auth/email/confirm") {
            contentType(ContentType.Application.Json)
            setBody(EmailConfirmRequest(email, code))
        }

        if (response.status.isSuccess()) {
            val authResponse = response.body<AuthResponse>()
            ResultData.Complete(authResponse)
        } else {
            val errorResponse = response.body<EmailConfirmResponse>()
            ResultData.Error(Exception(errorResponse.message ?: "Invalid code"))
        }
    } catch (e: Exception) {
        println("confirmEmail error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    suspend fun resendConfirmationEmail(email: String): ResultData<Boolean> = try {
        val response = client.post("$baseUrl/api/auth/email/resend") {
            contentType(ContentType.Application.Json)
            setBody(EmailResendRequest(email))
        }.body<EmailConfirmResponse>()

        if (response.success) {
            ResultData.Complete(true)
        } else {
            ResultData.Error(Exception(response.message ?: "Failed to resend"))
        }
    } catch (e: Exception) {
        println("resendConfirmationEmail error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    suspend fun requestPasswordReset(email: String): ResultData<Boolean> = try {
        val response = client.post("$baseUrl/api/auth/password/forgot") {
            contentType(ContentType.Application.Json)
            setBody(ForgotPasswordRequest(email))
        }.body<ForgotPasswordResponse>()

        if (response.success) {
            ResultData.Complete(true)
        } else {
            ResultData.Error(Exception(response.message ?: "Failed to send reset code"))
        }
    } catch (e: Exception) {
        println("requestPasswordReset error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    suspend fun verifyPasswordResetCode(email: String, code: String): ResultData<Boolean> = try {
        val response = client.post("$baseUrl/api/auth/password/verify-code") {
            contentType(ContentType.Application.Json)
            setBody(PasswordVerifyCodeRequest(email, code))
        }.body<ForgotPasswordResponse>()

        if (response.success) {
            ResultData.Complete(true)
        } else {
            ResultData.Error(Exception(response.message ?: "Invalid code"))
        }
    } catch (e: Exception) {
        println("verifyPasswordResetCode error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    suspend fun resetPasswordWithCode(email: String, code: String, newPassword: String): ResultData<Boolean> = try {
        val response = client.post("$baseUrl/api/auth/password/reset-with-code") {
            contentType(ContentType.Application.Json)
            setBody(PasswordResetWithCodeRequest(email, code, newPassword))
        }.body<ForgotPasswordResponse>()

        if (response.success) {
            ResultData.Complete(true)
        } else {
            ResultData.Error(Exception(response.message ?: "Failed to reset password"))
        }
    } catch (e: Exception) {
        println("resetPasswordWithCode error: ${e.message}")
        e.printStackTrace()
        ResultData.Error(e)
    }

    /**
     * Verifies the current user's session against the backend.
     * Returns:
     * - ResultData.Complete with user data if session is valid
     * - ResultData.Error with null exception if session is invalid (401/403)
     * - ResultData.Error with exception if network error occurred
     */
    suspend fun getCurrentUser(): ResultData<WriteopiaUserApi> = try {
        val response = client.get("$baseUrl/api/auth/user/current")

        if (response.status.isSuccess()) {
            ResultData.Complete(response.body<WriteopiaUserApi>())
        } else {
            // HTTP error (401, 403, etc.) - session is invalid
            // Return Error with null exception to distinguish from network errors
            ResultData.Error()
        }
    } catch (e: Exception) {
        // Network error - return with exception to indicate connectivity issue
        println("getCurrentUser error: ${e.message}")
        ResultData.Error(e)
    }

    /**
     * Redeems [refreshToken] for a new pair. The backend rotates it: once this succeeds there,
     * the token sent is used up, so the caller must not be cancelled between the call and
     * storing the answer (see TokenManager). A refusal is [RefreshRejectedException].
     */
    suspend fun refreshToken(refreshToken: String): ResultData<TokenRefreshResponse> = try {
        val response = client.post("$baseUrl/api/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody(RefreshTokenRequest(refreshToken))
        }

        when {
            response.status.isSuccess() -> ResultData.Complete(response.body<TokenRefreshResponse>())
            response.status.isRefusal() -> ResultData.Error(RefreshRejectedException(response.status.value))
            else -> ResultData.Error()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        println("refreshToken error: ${e.message}")
        ResultData.Error(e)
    }

    /**
     * Web-specific refresh: the refresh token travels in its HttpOnly cookie and the backend
     * answers by rotating both session cookies, so nothing is sent or returned in the body.
     */
    suspend fun refreshWeb(): ResultData<Unit> = try {
        val response = client.post("$baseUrl/api/auth/refresh/web")

        when {
            response.status.isSuccess() -> ResultData.Complete(Unit)
            response.status.isRefusal() -> ResultData.Error(RefreshRejectedException(response.status.value))
            else -> ResultData.Error()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        println("refreshWeb error: ${e.message}")
        ResultData.Error(e)
    }

    suspend fun logout(refreshToken: String): ResultData<Unit> = try {
        val response = client.post("$baseUrl/api/auth/logout") {
            contentType(ContentType.Application.Json)
            setBody(RefreshTokenRequest(refreshToken))
        }

        if (response.status.isSuccess()) {
            ResultData.Complete(Unit)
        } else {
            ResultData.Error()
        }
    } catch (e: Exception) {
        println("logout error: ${e.message}")
        ResultData.Error(e)
    }
}

/**
 * The backend refused the refresh token or session (401/403): revoked, expired or already used.
 * Trying again can't help; the person must sign in again. Network errors and 5xx are not this.
 */
class RefreshRejectedException(val status: Int) : Exception("Refresh refused with $status")

private fun HttpStatusCode.isRefusal(): Boolean =
    this == HttpStatusCode.Unauthorized || this == HttpStatusCode.Forbidden
