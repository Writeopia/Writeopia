@file:OptIn(ExperimentalTime::class)

package io.writeopia.auth.register

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.analytics.Analytics
import io.writeopia.analytics.AnalyticsTracker
import io.writeopia.analytics.TrackingConsent
import io.writeopia.analytics.TrackingConsentController
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.utils.PasswordStrength
import io.writeopia.auth.utils.PasswordValidationResult
import io.writeopia.auth.utils.PasswordValidator
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.utils.map
import io.writeopia.sdk.serialization.data.auth.RegisterResponse
import io.writeopia.sdk.serialization.data.toModel
import io.writeopia.sdk.serialization.response.LegalDocumentResponse
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Whether the username typed in the sign-up form can be used, as far as the app knows.
 */
enum class UsernameAvailability {
    /** Not checked: empty, not a valid username yet, or the check failed. */
    UNKNOWN,
    CHECKING,
    AVAILABLE,
    TAKEN,
}

/**
 * The Terms of Service or Privacy Policy being read from the sign-up form.
 */
sealed interface LegalDocumentState {
    data object Hidden : LegalDocumentState

    data class Loading(val type: String) : LegalDocumentState

    data class Loaded(val document: LegalDocumentResponse) : LegalDocumentState

    data class Failed(val type: String) : LegalDocumentState
}

// The NavigationActivity won't leak because it is the single activity of the whole project
internal class RegisterViewModel(
    private val authRepository: AuthRepository,
    private val authApi: AuthApi,
    private val analyticsTracker: AnalyticsTracker = Analytics,
    private val trackingConsent: TrackingConsentController = TrackingConsent.controller,
) : ViewModel() {

    private val _name = MutableStateFlow("")
    val name = _name.asStateFlow()

    private val _username = MutableStateFlow("")
    val username = _username.asStateFlow()

    private val _usernameAvailability = MutableStateFlow(UsernameAvailability.UNKNOWN)
    val usernameAvailability = _usernameAvailability.asStateFlow()

    private var usernameCheckJob: Job? = null

    private val _workspace = MutableStateFlow("")
    val company = _workspace.asStateFlow()

    private val _email = MutableStateFlow("")
    val email = _email.asStateFlow()

    // The code that verified [email], sent again so the backend can check it.
    private var verificationCode = ""

    private val _password = MutableStateFlow("")
    val password = _password.asStateFlow()

    private val _termsAccepted = MutableStateFlow(false)
    val termsAccepted = _termsAccepted.asStateFlow()

    private val _legalDocument = MutableStateFlow<LegalDocumentState>(LegalDocumentState.Hidden)
    val legalDocument = _legalDocument.asStateFlow()

    private var legalJob: Job? = null

    private val _register = MutableStateFlow<ResultData<Boolean>>(ResultData.Idle())
    val register = _register.asStateFlow()

    val passwordValidation: StateFlow<PasswordValidationResult> = _password
        .map { PasswordValidator.validate(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = PasswordValidator.validate("")
        )

    val canRegister: StateFlow<Boolean> = combine(
        _name,
        _username,
        _email,
        _workspace,
        passwordValidation
    ) { name, username, email, workspace, validation ->
        name.isNotBlank() &&
            isValidUsername(username) &&
            email.isNotBlank() &&
            isValidWorkspaceName(workspace) &&
            validation.strength == PasswordStrength.STRONG
    }.combine(_usernameAvailability) { filled, availability ->
        filled &&
            availability != UsernameAvailability.TAKEN &&
            availability != UsernameAvailability.CHECKING
    }.combine(_termsAccepted) { canRegister, accepted ->
        canRegister && accepted
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    fun nameChanged(name: String) {
        _name.value = name
    }

    fun usernameChanged(username: String) {
        if (username == _username.value) return

        _username.value = username
        checkUsernameAvailability(username)
    }

    /**
     * Asks the backend whether [username] is free, once the user stops typing for a moment.
     * A failed check leaves it UNKNOWN: registering still catches a taken username.
     */
    private fun checkUsernameAvailability(username: String) {
        usernameCheckJob?.cancel()

        if (!isValidUsername(username)) {
            _usernameAvailability.value = UsernameAvailability.UNKNOWN
            return
        }

        _usernameAvailability.value = UsernameAvailability.CHECKING

        usernameCheckJob = viewModelScope.launch {
            delay(USERNAME_CHECK_DELAY_MS)

            _usernameAvailability.value = when (val result = authApi.isUsernameAvailable(username)) {
                is ResultData.Complete -> if (result.data) {
                    UsernameAvailability.AVAILABLE
                } else {
                    UsernameAvailability.TAKEN
                }

                else -> UsernameAvailability.UNKNOWN
            }
        }
    }

    fun termsAcceptedChanged(accepted: Boolean) {
        _termsAccepted.value = accepted
    }

    /**
     * Loads and shows the [LegalDocumentResponse.type] (`terms` or `privacy`) document.
     */
    fun openLegalDocument(type: String) {
        legalJob?.cancel()
        _legalDocument.value = LegalDocumentState.Loading(type)

        legalJob = viewModelScope.launch {
            val result = authApi.legalDocument(type)

            // AuthApi turns a cancellation into an Error result: a cancelled request must not
            // overwrite the state of the newer one (or of a closed dialog).
            ensureActive()

            _legalDocument.value = when (result) {
                is ResultData.Complete -> LegalDocumentState.Loaded(result.data)
                else -> LegalDocumentState.Failed(type)
            }
        }
    }

    fun closeLegalDocument() {
        legalJob?.cancel()
        _legalDocument.value = LegalDocumentState.Hidden
    }

    fun workspaceChanged(company: String) {
        _workspace.value = company
    }

    /**
     * The email is verified before registering, in the email confirmation step.
     */
    fun setVerifiedEmail(email: String, code: String) {
        _email.value = email
        verificationCode = code
    }

    fun passwordChanged(password: String) {
        _password.value = password
    }

    fun onRegister() {
        _register.value = ResultData.Loading()

        viewModelScope.launch {
            try {
                // The version of the texts the user agreed to is the one served right now: the
                // backend refuses an older one.
                val legalVersion = when (val legal = authApi.legalDocument(LEGAL_TERMS)) {
                    is ResultData.Complete -> legal.data.version
                    else -> {
                        delay(300)
                        _register.value = ResultData.Error(Exception("Terms and Privacy Policy unavailable"))
                        return@launch
                    }
                }

                val result = authApi.register(
                    name = _name.value,
                    email = _email.value,
                    workspaceName = _workspace.value,
                    password = _password.value,
                    username = _username.value,
                    verificationCode = verificationCode,
                    acceptedLegalVersion = legalVersion,
                )

                _register.value = when (result) {
                    is ResultData.Complete -> {
                        val user = result.data.writeopiaUser.toModel()

                        authRepository.saveUser(user = user, selected = true)
                        analyticsTracker.setEnabled(true)
                        // A new account was never asked: this is only sent once it says yes.
                        trackingConsent.userChanged(user.id)
                        analyticsTracker.capture("user_signed_up")

                        // The email was verified before registering, so the
                        // account is active and can be signed in right away.
                        signIn(result.data)
                        ResultData.Complete(true)
                    }

                    is ResultData.Error -> {
                        delay(300)
                        result.map { false }
                    }

                    else -> {
                        delay(300)
                        ResultData.Idle()
                    }
                }
            } catch (e: Exception) {
                delay(300)
                _register.value = ResultData.Error(e)
            }
        }
    }

    private suspend fun signIn(response: RegisterResponse) {
        if (authRepository.useWebLogin) {
            // Web keeps the session in HttpOnly cookies, which only the web login sets.
            authApi.loginWeb(_email.value, _password.value)
            return
        }

        val accessToken = response.accessToken ?: return

        authRepository.saveTokens(
            userId = response.writeopiaUser.id,
            accessToken = accessToken,
            refreshToken = response.refreshToken,
            // 14 minutes from now, as a buffer before the access token expires.
            expiresAt = Clock.System.now().toEpochMilliseconds() + 14 * 60 * 1000L
        )
    }

    companion object {
        private const val USERNAME_CHECK_DELAY_MS = 400L

        // Same rules as the backend: 3 to 30 letters, digits, '-' or '_'.
        internal fun isValidUsername(username: String): Boolean =
            username.length in 3..30 && username.all { it.isLetterOrDigit() || it == '-' || it == '_' }

        /** Like the native apps: 3 to 30 characters, spaces around them aside. */
        internal fun isValidWorkspaceName(name: String): Boolean = name.trim().length in 3..30
    }
}
