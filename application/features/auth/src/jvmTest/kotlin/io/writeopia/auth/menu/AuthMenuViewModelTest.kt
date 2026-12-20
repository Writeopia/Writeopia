package io.writeopia.auth.menu

import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.writeopia.LocalAiRepository
import io.writeopia.analytics.InMemoryTrackingConsentStore
import io.writeopia.analytics.TrackingConsentController
import io.writeopia.analytics.TrackingConsentState
import io.writeopia.analytics.testing.FakeAnalyticsTracker
import io.writeopia.auth.apple.AppleCredential
import io.writeopia.auth.core.data.AppleSignUpRequiredException
import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.core.data.AccountDeletionPendingException
import io.writeopia.auth.core.data.GoogleSignUpRequiredException
import io.writeopia.auth.core.data.UsernameTakenException
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.auth.google.GoogleCredential
import io.writeopia.core.configuration.repository.ConfigurationRepository
import io.writeopia.core.folders.repository.folder.NotesUseCase
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.data.auth.AppleSignUpRequiredResponse
import io.writeopia.sdk.serialization.data.auth.AuthResponse
import io.writeopia.sdk.serialization.data.auth.GoogleSignUpRequiredResponse
import io.writeopia.sdk.serialization.response.LegalDocumentResponse
import io.writeopia.sdk.serialization.data.WriteopiaUserApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AuthMenuViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var authRepository: AuthRepository
    private lateinit var authApi: AuthApi
    private lateinit var configRepository: ConfigurationRepository
    private lateinit var notesUseCase: NotesUseCase
    private lateinit var localAiRepository: LocalAiRepository
    private lateinit var analyticsTracker: FakeAnalyticsTracker
    private lateinit var consentStore: InMemoryTrackingConsentStore
    private lateinit var trackingConsent: TrackingConsentController

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = mockk(relaxed = true)
        authApi = mockk(relaxed = true)
        configRepository = mockk(relaxed = true)
        notesUseCase = mockk(relaxed = true)
        localAiRepository = mockk(relaxed = true)
        analyticsTracker = FakeAnalyticsTracker()
        consentStore = InMemoryTrackingConsentStore()
        trackingConsent = TrackingConsentController(analyticsTracker, consentStore)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `onLoginRequest should call enableUser when login succeeds and admin key is available`() = runTest {
        // Given
        val testUser = WriteopiaUserApi(
            id = "user-123",
            name = "Test User",
            email = "test@example.com"
        )
        val authResponse = AuthResponse(
            writeopiaUser = testUser,
            accessToken = "jwt-token",
            refreshToken = "refresh-token"
        )

        coEvery { authApi.login(any(), any()) } returns ResultData.Complete(authResponse)
        coEvery { authRepository.unselectAllUsers() } just Runs
        coEvery { authRepository.saveUser(any(), any()) } just Runs
        coEvery { authRepository.saveTokens(any(), any(), any(), any()) } just Runs
        coEvery { authApi.enableUser(any(), any()) } returns ResultData.Complete(Unit)

        val viewModel = AuthMenuViewModel(
            authRepository = authRepository,
            authApi = authApi,
            configRepository = configRepository,
            notesUseCase = notesUseCase,
            localAiRepository = localAiRepository,
            analyticsTracker = analyticsTracker,
            trackingConsent = trackingConsent
        )
        viewModel.emailChanged("test@example.com")
        viewModel.passwordChanged("password123")

        // When
        viewModel.onLoginRequest()
        advanceUntilIdle()

        // Then - verify login was called
        coVerify { authApi.login("test@example.com", "password123") }
        coVerify { authRepository.unselectAllUsers() }
        coVerify { authRepository.saveUser(any(), selected = true) }
        coVerify { authRepository.saveTokens("user-123", "jwt-token", "refresh-token", any()) }
    }

    @Test
    fun `onLoginRequest should not call enableUser when login fails`() = runTest {
        // Given
        coEvery { authApi.login(any(), any()) } returns ResultData.Error(Exception("Login failed"))

        val viewModel = AuthMenuViewModel(
            authRepository = authRepository,
            authApi = authApi,
            configRepository = configRepository,
            notesUseCase = notesUseCase,
            localAiRepository = localAiRepository,
            analyticsTracker = analyticsTracker,
            trackingConsent = trackingConsent
        )
        viewModel.emailChanged("test@example.com")
        viewModel.passwordChanged("wrong-password")

        // When
        viewModel.onLoginRequest()
        advanceUntilIdle()

        // Then - enableUser should never be called
        coVerify(exactly = 0) { authApi.enableUser(any(), any()) }
    }

    @Test
    fun `onLoginRequest should handle login exception gracefully`() = runTest {
        // Given
        coEvery { authApi.login(any(), any()) } throws RuntimeException("Network error")

        val viewModel = AuthMenuViewModel(
            authRepository = authRepository,
            authApi = authApi,
            configRepository = configRepository,
            notesUseCase = notesUseCase,
            localAiRepository = localAiRepository,
            analyticsTracker = analyticsTracker,
            trackingConsent = trackingConsent
        )
        viewModel.emailChanged("test@example.com")
        viewModel.passwordChanged("password123")

        // When
        viewModel.onLoginRequest()
        advanceUntilIdle()

        // Then - should not crash and enableUser should not be called
        coVerify(exactly = 0) { authApi.enableUser(any(), any()) }
    }

    @Test
    fun `onLoginRequest should save user and tokens on successful login`() = runTest {
        // Given
        val testUser = WriteopiaUserApi(
            id = "user-456",
            name = "Another User",
            email = "another@example.com"
        )
        val authResponse = AuthResponse(
            writeopiaUser = testUser,
            accessToken = "new-jwt-token",
            refreshToken = "new-refresh-token"
        )

        coEvery { authApi.login(any(), any()) } returns ResultData.Complete(authResponse)

        val viewModel = AuthMenuViewModel(
            authRepository = authRepository,
            authApi = authApi,
            configRepository = configRepository,
            notesUseCase = notesUseCase,
            localAiRepository = localAiRepository,
            analyticsTracker = analyticsTracker,
            trackingConsent = trackingConsent
        )
        viewModel.emailChanged("another@example.com")
        viewModel.passwordChanged("secure-pass")

        // When
        viewModel.onLoginRequest()
        advanceUntilIdle()

        // Then
        coVerify { authRepository.unselectAllUsers() }
        coVerify { authRepository.saveUser(match { it.id == "user-456" }, selected = true) }
        coVerify { authRepository.saveTokens("user-456", "new-jwt-token", "new-refresh-token", any()) }
    }

    @Test
    fun `onLoginRequest should not save tokens when accessToken is null`() = runTest {
        // Given
        val testUser = WriteopiaUserApi(
            id = "user-789",
            name = "User Without Token",
            email = "notoken@example.com"
        )
        val authResponse = AuthResponse(
            writeopiaUser = testUser,
            accessToken = null,
            refreshToken = null
        )

        coEvery { authApi.login(any(), any()) } returns ResultData.Complete(authResponse)

        val viewModel = AuthMenuViewModel(
            authRepository = authRepository,
            authApi = authApi,
            configRepository = configRepository,
            notesUseCase = notesUseCase,
            localAiRepository = localAiRepository,
            analyticsTracker = analyticsTracker,
            trackingConsent = trackingConsent
        )
        viewModel.emailChanged("notoken@example.com")
        viewModel.passwordChanged("password")

        // When
        viewModel.onLoginRequest()
        advanceUntilIdle()

        // Then - saveTokens should not be called
        coVerify(exactly = 0) { authRepository.saveTokens(any(), any(), any(), any()) }
    }

    @Test
    fun `onLoginRequest should support logging in with username and save user email if unconfirmed`() = runTest {
        // Given
        val testUser = WriteopiaUserApi(
            id = "user-username-123",
            name = "Username User",
            email = "realemail@example.com"
        )
        val authResponse = AuthResponse(
            writeopiaUser = testUser,
            accessToken = null,
            refreshToken = null,
            enabled = false
        )

        coEvery { authApi.login(any(), any()) } returns ResultData.Complete(authResponse)
        coEvery { authRepository.savePendingConfirmationEmail(any()) } just Runs

        val viewModel = AuthMenuViewModel(
            authRepository = authRepository,
            authApi = authApi,
            configRepository = configRepository,
            notesUseCase = notesUseCase,
            localAiRepository = localAiRepository,
            analyticsTracker = analyticsTracker,
            trackingConsent = trackingConsent
        )
        viewModel.emailChanged("my_username")
        viewModel.passwordChanged("password123")

        // When
        viewModel.onLoginRequest()
        advanceUntilIdle()

        // Then - verify login was called with username and real email was saved
        coVerify { authApi.login("my_username", "password123") }
        coVerify { authRepository.savePendingConfirmationEmail("realemail@example.com") }
    }

    private fun viewModel() = AuthMenuViewModel(
        authRepository = authRepository,
        authApi = authApi,
        configRepository = configRepository,
        notesUseCase = notesUseCase,
        localAiRepository = localAiRepository,
        analyticsTracker = analyticsTracker,
        trackingConsent = trackingConsent
    )

    private val googleUser = WriteopiaUserApi(id = "google-user", name = "Ana", email = "ana@example.com")

    @Test
    fun `onGoogleLoginRequest should post the id token and save user and tokens`() = runTest {
        coEvery { authApi.loginWithGoogle(any()) } returns ResultData.Complete(
            AuthResponse(writeopiaUser = googleUser, accessToken = "g-access", refreshToken = "g-refresh")
        )
        val viewModel = viewModel()

        viewModel.onGoogleLoginRequest(GoogleCredential.IdToken("google-id-token"))
        advanceUntilIdle()

        coVerify { authApi.loginWithGoogle(match { it.idToken == "google-id-token" && it.code == null }) }
        coVerify(exactly = 0) { authApi.loginWithGoogleWeb(any()) }
        coVerify { authRepository.unselectAllUsers() }
        coVerify { authRepository.saveUser(match { it.id == "google-user" }, selected = true) }
        coVerify { authRepository.saveTokens("google-user", "g-access", "g-refresh", any()) }
        val state = viewModel.loginState.value
        assertIs<ResultData.Complete<Boolean>>(state)
        assertTrue(state.data)
    }

    @Test
    fun `onGoogleLoginRequest should map every auth code field into the request`() = runTest {
        coEvery { authApi.loginWithGoogle(any()) } returns ResultData.Complete(
            AuthResponse(writeopiaUser = googleUser, accessToken = "a", refreshToken = "r")
        )
        val viewModel = viewModel()

        viewModel.onGoogleLoginRequest(
            GoogleCredential.AuthCode(
                code = "code-1",
                codeVerifier = "verifier-1",
                redirectUri = "http://127.0.0.1:5000/callback",
                clientId = "desktop-client"
            )
        )
        advanceUntilIdle()

        coVerify {
            authApi.loginWithGoogle(
                match {
                    it.idToken == null &&
                        it.code == "code-1" &&
                        it.codeVerifier == "verifier-1" &&
                        it.redirectUri == "http://127.0.0.1:5000/callback" &&
                        it.clientId == "desktop-client"
                }
            )
        }
    }

    @Test
    fun `onGoogleLoginRequest should use the web endpoint when the repository uses web login`() = runTest {
        coEvery { authRepository.useWebLogin } returns true
        coEvery { authApi.loginWithGoogleWeb(any()) } returns ResultData.Complete(
            AuthResponse(writeopiaUser = googleUser, accessToken = null, refreshToken = null)
        )
        val viewModel = viewModel()

        viewModel.onGoogleLoginRequest(GoogleCredential.AuthCode("c", null, "https://app", "web-client"))
        advanceUntilIdle()

        coVerify { authApi.loginWithGoogleWeb(match { it.code == "c" && it.clientId == "web-client" }) }
        coVerify(exactly = 0) { authApi.loginWithGoogle(any()) }
        // Web keeps tokens in cookies, nothing to persist locally.
        coVerify(exactly = 0) { authRepository.saveTokens(any(), any(), any(), any()) }
        coVerify { authRepository.saveUser(match { it.id == "google-user" }, selected = true) }
    }

    @Test
    fun `onGoogleLoginRequest should flag account deletion pending on 403`() = runTest {
        coEvery { authApi.loginWithGoogle(any()) } returns ResultData.Error(AccountDeletionPendingException())
        val viewModel = viewModel()

        viewModel.onGoogleLoginRequest(GoogleCredential.IdToken("t"))
        advanceUntilIdle()

        assertTrue(viewModel.accountDeletionPending.value)
        assertIs<ResultData.Error<Boolean>>(viewModel.loginState.value)
        coVerify(exactly = 0) { authRepository.saveUser(any(), any()) }
    }

    @Test
    fun `onGoogleLoginRequest should handle api exception gracefully`() = runTest {
        coEvery { authApi.loginWithGoogle(any()) } throws RuntimeException("Network error")
        val viewModel = viewModel()

        viewModel.onGoogleLoginRequest(GoogleCredential.IdToken("t"))
        advanceUntilIdle()

        val state = viewModel.loginState.value
        assertIs<ResultData.Error<Boolean>>(state)
        assertEquals("Network error", state.exception?.message)
    }

    @Test
    fun `onExternalSignInFailed should surface the platform error as a login error`() = runTest {
        val viewModel = viewModel()

        viewModel.onExternalSignInFailed(IllegalStateException("popup blocked"))

        val state = viewModel.loginState.value
        assertIs<ResultData.Error<Boolean>>(state)
        assertEquals("popup blocked", state.exception?.message)
        coVerify(exactly = 0) { authApi.loginWithGoogle(any()) }
    }

    private val signUpRequired = GoogleSignUpRequiredException(
        GoogleSignUpRequiredResponse(
            idToken = "verified-token",
            email = "ana@example.com",
            name = "Ana",
            suggestedUsername = "ana",
        )
    )

    @Test
    fun `a google account with no writeopia account opens the sign-up step`() = runTest {
        coEvery { authApi.loginWithGoogle(any()) } returns ResultData.Error(signUpRequired)
        val viewModel = viewModel()

        viewModel.onGoogleLoginRequest(GoogleCredential.AuthCode("c", "v", "http://127.0.0.1", "desktop"))
        advanceUntilIdle()

        val signUp = assertNotNull(viewModel.externalSignUp.value)
        assertEquals("verified-token", signUp.token)
        assertEquals(ExternalProvider.GOOGLE, signUp.provider)
        assertEquals("ana", signUp.username)
        assertFalse(signUp.canCreate)
        assertIs<ResultData.Idle<Boolean>>(viewModel.loginState.value)
        coVerify(exactly = 0) { authRepository.saveUser(any(), any()) }
    }

    @Test
    fun `the sign-up sends the token back with the username and the current terms`() = runTest {
        coEvery { authApi.loginWithGoogle(match { it.username == null }) } returns ResultData.Error(signUpRequired)
        coEvery { authApi.loginWithGoogle(match { it.username != null }) } returns ResultData.Complete(
            AuthResponse(writeopiaUser = googleUser, accessToken = "a", refreshToken = "r")
        )
        coEvery { authApi.legalDocument("terms") } returns ResultData.Complete(
            LegalDocumentResponse(type = "terms", version = "v-now", effectiveDate = "", title = "Terms", sections = emptyList())
        )
        val viewModel = viewModel()

        viewModel.onGoogleLoginRequest(GoogleCredential.IdToken("t"))
        advanceUntilIdle()
        viewModel.signUpUsernameChanged("ana_silva")
        viewModel.signUpTermsAcceptedChanged(true)
        viewModel.confirmExternalSignUp()
        advanceUntilIdle()

        coVerify {
            authApi.loginWithGoogle(
                match {
                    it.idToken == "verified-token" && it.username == "ana_silva" && it.acceptedLegalVersion == "v-now"
                }
            )
        }
        assertNull(viewModel.externalSignUp.value)
        coVerify { authRepository.saveUser(match { it.id == "google-user" }, selected = true) }
        assertIs<ResultData.Complete<Boolean>>(viewModel.loginState.value)
    }

    @Test
    fun `a taken username keeps the sign-up step open and says so`() = runTest {
        coEvery { authApi.loginWithGoogle(match { it.username == null }) } returns ResultData.Error(signUpRequired)
        coEvery { authApi.loginWithGoogle(match { it.username != null }) } returns
            ResultData.Error(UsernameTakenException())
        coEvery { authApi.legalDocument("terms") } returns ResultData.Complete(
            LegalDocumentResponse(type = "terms", version = "v-now", effectiveDate = "", title = "Terms", sections = emptyList())
        )
        val viewModel = viewModel()

        viewModel.onGoogleLoginRequest(GoogleCredential.IdToken("t"))
        advanceUntilIdle()
        viewModel.signUpTermsAcceptedChanged(true)
        viewModel.confirmExternalSignUp()
        advanceUntilIdle()

        val signUp = assertNotNull(viewModel.externalSignUp.value)
        assertEquals(ExternalSignUpError.USERNAME_TAKEN, signUp.error)
        assertFalse(signUp.inProgress)
        coVerify(exactly = 0) { authRepository.saveUser(any(), any()) }
    }

    @Test
    fun `onLoginRequest should track user_logged_in on successful login`() = runTest {
        // Given
        val testUser = WriteopiaUserApi(
            id = "user-123",
            name = "Test User",
            email = "test@example.com"
        )
        val authResponse = AuthResponse(
            writeopiaUser = testUser,
            accessToken = "jwt-token",
            refreshToken = "refresh-token"
        )

        coEvery { authApi.login(any(), any()) } returns ResultData.Complete(authResponse)

        val viewModel = AuthMenuViewModel(
            authRepository = authRepository,
            authApi = authApi,
            configRepository = configRepository,
            notesUseCase = notesUseCase,
            localAiRepository = localAiRepository,
            analyticsTracker = analyticsTracker,
            trackingConsent = trackingConsent
        )
        viewModel.emailChanged("test@example.com")
        viewModel.passwordChanged("password123")

        // When
        viewModel.onLoginRequest()
        advanceUntilIdle()

        // Then
        assertEquals(1, analyticsTracker.capturedEvents.size)
        assertEquals("user_logged_in", analyticsTracker.capturedEvents.single().event)
    }

    @Test
    fun `onLoginRequest should track login_failed when login errors`() = runTest {
        // Given
        coEvery { authApi.login(any(), any()) } returns ResultData.Error(Exception("Login failed"))

        val viewModel = AuthMenuViewModel(
            authRepository = authRepository,
            authApi = authApi,
            configRepository = configRepository,
            notesUseCase = notesUseCase,
            localAiRepository = localAiRepository,
            analyticsTracker = analyticsTracker,
            trackingConsent = trackingConsent
        )
        viewModel.emailChanged("test@example.com")
        viewModel.passwordChanged("wrong-password")

        // When
        viewModel.onLoginRequest()
        advanceUntilIdle()

        // Then
        assertEquals(1, analyticsTracker.capturedEvents.size)
        assertEquals("login_failed", analyticsTracker.capturedEvents.single().event)
        // Tracking is enabled as soon as an online login is attempted, not only on success,
        // so a real tracker's isEnabled gate doesn't swallow this event.
        assertTrue(analyticsTracker.isEnabled)
    }

    @Test
    fun `onLoginRequest should not track user_logged_in when email is unconfirmed`() = runTest {
        // Given
        val testUser = WriteopiaUserApi(
            id = "user-username-123",
            name = "Username User",
            email = "realemail@example.com"
        )
        val authResponse = AuthResponse(
            writeopiaUser = testUser,
            accessToken = null,
            refreshToken = null,
            enabled = false
        )

        coEvery { authApi.login(any(), any()) } returns ResultData.Complete(authResponse)
        coEvery { authRepository.savePendingConfirmationEmail(any()) } just Runs

        val viewModel = AuthMenuViewModel(
            authRepository = authRepository,
            authApi = authApi,
            configRepository = configRepository,
            notesUseCase = notesUseCase,
            localAiRepository = localAiRepository,
            analyticsTracker = analyticsTracker,
            trackingConsent = trackingConsent
        )
        viewModel.emailChanged("my_username")
        viewModel.passwordChanged("password123")

        // When
        viewModel.onLoginRequest()
        advanceUntilIdle()

        // Then - unconfirmed email is neither a successful login nor a failure
        assertEquals(emptyList(), analyticsTracker.capturedEvents)
    }

    @Test
    fun `a login loads the consent the user gave on this device`() = runTest {
        val previous = TrackingConsentController(analyticsTracker, consentStore)
        previous.userChanged("user-123")
        previous.decide(granted = true)
        coEvery { authApi.login(any(), any()) } returns ResultData.Complete(
            AuthResponse(
                writeopiaUser = WriteopiaUserApi(id = "user-123", name = "Ana", email = "ana@example.com"),
                accessToken = "a",
                refreshToken = "r"
            )
        )
        val viewModel = viewModel()

        viewModel.onLoginRequest()
        advanceUntilIdle()

        assertEquals(TrackingConsentState.Decided("user-123", granted = true), trackingConsent.state.value)
        assertTrue(analyticsTracker.hasConsent)
    }

    @Test
    fun `a user who never answered is asked and not tracked`() = runTest {
        coEvery { authApi.login(any(), any()) } returns ResultData.Complete(
            AuthResponse(
                writeopiaUser = WriteopiaUserApi(id = "user-new", name = "Bia", email = "bia@example.com"),
                accessToken = "a",
                refreshToken = "r"
            )
        )
        val viewModel = viewModel()

        viewModel.onLoginRequest()
        advanceUntilIdle()

        assertEquals(TrackingConsentState.Undecided("user-new"), trackingConsent.state.value)
        assertFalse(analyticsTracker.hasConsent)
    }

    @Test
    fun `a login attempt is not covered by the consent of the previous user`() = runTest {
        trackingConsent.userChanged("someone-else")
        trackingConsent.decide(granted = true)
        coEvery { authApi.login(any(), any()) } returns ResultData.Error(Exception("Login failed"))
        val viewModel = viewModel()

        viewModel.onLoginRequest()
        advanceUntilIdle()

        assertEquals(TrackingConsentState.NoUser, trackingConsent.state.value)
        assertFalse(analyticsTracker.hasConsent)
    }

    @Test
    fun `choosing the offline space turns consent off`() = runTest {
        trackingConsent.userChanged("user-123")
        trackingConsent.decide(granted = true)
        val viewModel = viewModel()

        viewModel.useOffline {}
        advanceUntilIdle()

        assertEquals(TrackingConsentState.NoUser, trackingConsent.state.value)
        assertFalse(analyticsTracker.hasConsent)
    }

    private val appleCredential = AppleCredential(
        identityToken = "apple-id-token",
        authorizationCode = "apple-code",
        nonce = "raw-nonce",
        name = "Ana Silva",
    )

    private val appleSignUpRequired = AppleSignUpRequiredException(
        AppleSignUpRequiredResponse(
            signUpToken = "apple-sign-up",
            email = "x7k2@privaterelay.appleid.com",
            name = "Ana Silva",
            suggestedUsername = "ana",
        )
    )

    @Test
    fun `onAppleLoginRequest should post the relayed answer and save user and tokens`() = runTest {
        coEvery { authApi.loginWithApple(any()) } returns ResultData.Complete(
            AuthResponse(writeopiaUser = googleUser, accessToken = "a-access", refreshToken = "a-refresh")
        )
        val viewModel = viewModel()

        viewModel.onAppleLoginRequest(appleCredential)
        advanceUntilIdle()

        coVerify {
            authApi.loginWithApple(
                match {
                    it.identityToken == "apple-id-token" &&
                        it.authorizationCode == "apple-code" &&
                        it.nonce == "raw-nonce" &&
                        it.name == "Ana Silva"
                }
            )
        }
        coVerify { authRepository.saveTokens("google-user", "a-access", "a-refresh", any()) }
        val state = viewModel.loginState.value
        assertIs<ResultData.Complete<Boolean>>(state)
        assertTrue(state.data)
    }

    @Test
    fun `onAppleLoginRequest should flag account deletion pending on 403`() = runTest {
        coEvery { authApi.loginWithApple(any()) } returns ResultData.Error(AccountDeletionPendingException())
        val viewModel = viewModel()

        viewModel.onAppleLoginRequest(appleCredential)
        advanceUntilIdle()

        assertTrue(viewModel.accountDeletionPending.value)
        coVerify(exactly = 0) { authRepository.saveUser(any(), any()) }
    }

    @Test
    fun `an apple id with no writeopia account signs up with the sign-up token`() = runTest {
        coEvery { authApi.loginWithApple(match { it.signUpToken == null }) } returns ResultData.Error(appleSignUpRequired)
        coEvery { authApi.loginWithApple(match { it.signUpToken != null }) } returns ResultData.Complete(
            AuthResponse(writeopiaUser = googleUser, accessToken = "a", refreshToken = "r")
        )
        coEvery { authApi.legalDocument("terms") } returns ResultData.Complete(
            LegalDocumentResponse(type = "terms", version = "v-now", effectiveDate = "", title = "Terms", sections = emptyList())
        )
        val viewModel = viewModel()

        viewModel.onAppleLoginRequest(appleCredential)
        advanceUntilIdle()

        val signUp = assertNotNull(viewModel.externalSignUp.value)
        assertEquals(ExternalProvider.APPLE, signUp.provider)
        assertEquals("apple-sign-up", signUp.token)
        assertEquals("x7k2@privaterelay.appleid.com", signUp.email)
        assertIs<ResultData.Idle<Boolean>>(viewModel.loginState.value)

        viewModel.signUpUsernameChanged(" ana_silva ")
        viewModel.signUpTermsAcceptedChanged(true)
        viewModel.confirmExternalSignUp()
        advanceUntilIdle()

        coVerify {
            authApi.loginWithApple(
                match {
                    it.signUpToken == "apple-sign-up" &&
                        it.username == "ana_silva" &&
                        it.acceptedLegalVersion == "v-now" &&
                        it.identityToken == null
                }
            )
        }
        coVerify(exactly = 0) { authApi.loginWithGoogle(any()) }
        assertNull(viewModel.externalSignUp.value)
        assertIs<ResultData.Complete<Boolean>>(viewModel.loginState.value)
    }

    @Test
    fun `a taken username keeps the apple sign-up step open and says so`() = runTest {
        coEvery { authApi.loginWithApple(match { it.signUpToken == null }) } returns ResultData.Error(appleSignUpRequired)
        coEvery { authApi.loginWithApple(match { it.signUpToken != null }) } returns
            ResultData.Error(UsernameTakenException())
        coEvery { authApi.legalDocument("terms") } returns ResultData.Complete(
            LegalDocumentResponse(type = "terms", version = "v-now", effectiveDate = "", title = "Terms", sections = emptyList())
        )
        val viewModel = viewModel()

        viewModel.onAppleLoginRequest(appleCredential)
        advanceUntilIdle()
        viewModel.signUpTermsAcceptedChanged(true)
        viewModel.confirmExternalSignUp()
        advanceUntilIdle()

        val signUp = assertNotNull(viewModel.externalSignUp.value)
        assertEquals(ExternalSignUpError.USERNAME_TAKEN, signUp.error)
        assertFalse(signUp.inProgress)
    }

    @Test
    fun `the space choice forgets a private space chosen before`() = runTest(testDispatcher) {
        coEvery { authRepository.getUser() } returns WriteopiaUser.disconnectedUser()

        viewModel().forgetPrivateSpaceChoice()
        advanceUntilIdle()

        coVerify { authRepository.unselectAllUsers() }
        coVerify { authRepository.unselectAllWorkspaces() }
    }

    @Test
    fun `the space choice leaves an online account as it is`() = runTest(testDispatcher) {
        coEvery { authRepository.getUser() } returns WriteopiaUser(id = "user-123", email = "a@b.c", name = "Ana")

        viewModel().forgetPrivateSpaceChoice()
        advanceUntilIdle()

        coVerify(exactly = 0) { authRepository.unselectAllUsers() }
        coVerify(exactly = 0) { authRepository.unselectAllWorkspaces() }
    }

    @Test
    fun `choosing the private space right away is not undone by the forgetting`() = runTest(testDispatcher) {
        coEvery { authRepository.getUser() } returns WriteopiaUser.disconnectedUser()
        val calls = mutableListOf<String>()
        coEvery { authRepository.unselectAllWorkspaces() } answers { calls += "unselect" }
        coEvery { authRepository.useOffline() } answers { calls += "useOffline" }
        coEvery { configRepository.hasFirstConfiguration(any()) } returns true

        val viewModel = viewModel()
        viewModel.forgetPrivateSpaceChoice()
        viewModel.useOffline {}
        advanceUntilIdle()

        assertEquals(listOf("unselect", "useOffline"), calls)
    }

    @Test
    fun `the open space waits for the forgetting of the private space`() = runTest(testDispatcher) {
        coEvery { authRepository.getUser() } returns WriteopiaUser.disconnectedUser()
        val calls = mutableListOf<String>()
        coEvery { authRepository.unselectAllWorkspaces() } answers { calls += "unselect" }

        val viewModel = viewModel()
        viewModel.forgetPrivateSpaceChoice()
        viewModel.afterForgettingSpaceChoice { calls += "toLogin" }
        advanceUntilIdle()

        assertEquals(listOf("unselect", "toLogin"), calls)
    }
}
