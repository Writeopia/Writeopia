package io.writeopia.api.core.auth.routing

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.post
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.models.toApi
import io.writeopia.api.core.auth.repository.confirmEmailIfNotPendingDeletion
import io.writeopia.api.core.auth.repository.getUserByEmail
import io.writeopia.api.core.auth.repository.isCodeValid
import io.writeopia.api.core.auth.repository.updateConfirmationCode
import io.writeopia.api.core.auth.service.EmailVerificationService
import io.writeopia.api.core.auth.service.RefreshTokenService
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.api.core.email.EmailService
import io.writeopia.connection.logger
import io.writeopia.sdk.serialization.data.auth.AuthResponse
import io.writeopia.sdk.serialization.data.auth.EmailConfirmRequest
import io.writeopia.sdk.serialization.data.auth.EmailConfirmResponse
import io.writeopia.sdk.serialization.data.auth.EmailResendRequest
import io.writeopia.sql.WriteopiaDbBackend

fun Routing.emailRoute(
    writeopiaDb: WriteopiaDbBackend,
    allowlist: AccountAllowlist = AccountAllowlist.OPEN,
) {
    // Step 1 of sign-up: email a code to prove ownership of the address. No account exists yet.
    post("/api/auth/register/email/send") {
        try {
            val request = call.receive<EmailResendRequest>()
            val email = request.email.trim().lowercase()

            if (!REGISTER_EMAIL_REGEX.matches(email)) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    EmailConfirmResponse(success = false, message = "Invalid email address format")
                )
                return@post
            }

            // Before any mail goes out: a restricted environment sends nothing to strangers.
            if (!allowlist.allows(email)) {
                logger.info("Registration code refused, email not on the allowlist: $email")
                call.respond(
                    HttpStatusCode.Forbidden,
                    EmailConfirmResponse(success = false, message = AccountAllowlist.NOT_ALLOWED_MESSAGE)
                )
                return@post
            }

            // Every outcome but a mail failure gets the same response, so this endpoint can't
            // be used to find out which emails already have an account.
            when (EmailVerificationService.requestCode(writeopiaDb, email)) {
                EmailVerificationService.RequestOutcome.Sent -> {
                    logger.info("Registration code sent to: $email")
                    call.respond(HttpStatusCode.OK, registerCodeGenericResponse)
                }

                EmailVerificationService.RequestOutcome.AlreadyRegistered -> {
                    logger.info("Registration code skipped, email already registered: $email")
                    call.respond(HttpStatusCode.OK, registerCodeGenericResponse)
                }

                EmailVerificationService.RequestOutcome.Throttled -> {
                    logger.info("Registration code skipped, one was sent moments ago: $email")
                    call.respond(HttpStatusCode.OK, registerCodeGenericResponse)
                }

                EmailVerificationService.RequestOutcome.SendFailed -> {
                    logger.error("Failed to send registration code to: $email")
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        EmailConfirmResponse(success = false, message = "Failed to send email")
                    )
                }
            }
        } catch (e: Exception) {
            logger.error("Error sending registration code: ${e.message}")
            e.printStackTrace()
            call.respond(
                HttpStatusCode.InternalServerError,
                EmailConfirmResponse(success = false, message = "An error occurred")
            )
        }
    }

    // Step 2 of sign-up: check the code so the client can move on to the account details form.
    // The code is not consumed here; /api/auth/register checks it again and consumes it.
    post("/api/auth/register/email/verify") {
        try {
            val request = call.receive<EmailConfirmRequest>()
            val email = request.email.trim().lowercase()

            if (EmailVerificationService.checkCode(writeopiaDb, email, request.code)) {
                logger.info("Registration code verified for: $email")
                call.respond(
                    HttpStatusCode.OK,
                    EmailConfirmResponse(success = true, message = "Email verified")
                )
            } else {
                logger.warn("Invalid or expired registration code for: $email")
                call.respond(
                    HttpStatusCode.BadRequest,
                    EmailConfirmResponse(success = false, message = "Invalid or expired verification code")
                )
            }
        } catch (e: Exception) {
            logger.error("Error verifying registration code: ${e.message}")
            e.printStackTrace()
            call.respond(
                HttpStatusCode.InternalServerError,
                EmailConfirmResponse(success = false, message = "An error occurred")
            )
        }
    }

    // Legacy: confirms accounts created before sign-up required a verified email. Those are the
    // only accounts that can still be EMAIL_CONFIRMATION_PENDING.
    post("/api/auth/email/confirm") {
        try {
            val request = call.receive<EmailConfirmRequest>()
            logger.info("Email confirmation request for: ${request.email}")

            val isValid = writeopiaDb.isCodeValid(request.email, request.code)

            if (isValid) {
                // Before the account is activated or its code cleared.
                val pending = writeopiaDb.getUserByEmail(request.email)
                if (pending != null && !allowlist.allows(pending.email)) {
                    logger.info("Email confirmation refused, email not on the allowlist: ${request.email}")
                    call.respond(
                        HttpStatusCode.Forbidden,
                        EmailConfirmResponse(success = false, message = AccountAllowlist.NOT_ALLOWED_MESSAGE)
                    )
                    return@post
                }

                val confirmed = writeopiaDb.confirmEmailIfNotPendingDeletion(request.email)

                if (!confirmed) {
                    logger.warn("Email confirmation rejected, account is being deleted or suspended: ${request.email}")
                    call.respond(
                        HttpStatusCode.Conflict,
                        EmailConfirmResponse(success = false, message = "Account can't be confirmed")
                    )
                    return@post
                }

                val user = writeopiaDb.getUserByEmail(request.email)

                if (user != null) {
                    val tokenPair = with(RefreshTokenService) {
                        writeopiaDb.generateAndStoreTokens(user.id)
                    }
                    logger.info("Email confirmed successfully for: ${request.email}")
                    call.respond(
                        HttpStatusCode.OK,
                        AuthResponse(
                            accessToken = tokenPair.accessToken,
                            refreshToken = tokenPair.refreshToken,
                            writeopiaUser = user.toApi(),
                            enabled = true
                        )
                    )
                } else {
                    logger.error("User not found after email confirmation: ${request.email}")
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        EmailConfirmResponse(success = false, message = "User not found")
                    )
                }
            } else {
                logger.warn("Invalid or expired confirmation code for: ${request.email}")
                call.respond(
                    HttpStatusCode.BadRequest,
                    EmailConfirmResponse(
                        success = false,
                        message = "Invalid or expired confirmation code"
                    )
                )
            }
        } catch (e: Exception) {
            logger.error("Error during email confirmation: ${e.message}")
            e.printStackTrace()
            call.respond(
                HttpStatusCode.InternalServerError,
                EmailConfirmResponse(success = false, message = "An error occurred")
            )
        }
    }

    post("/api/auth/email/resend") {
        try {
            val request = call.receive<EmailResendRequest>()
            logger.info("Resend confirmation email request for: ${request.email}")

            val user = writeopiaDb.getUserByEmail(request.email)

            // Unknown, already active and deletion-pending accounts all receive the same generic
            // response as an eligible account, so the endpoint cannot be used to enumerate
            // accounts or probe their activation state. The real outcome is only logged.
            when {
                user == null -> {
                    logger.warn("User not found for email: ${request.email}")
                    call.respond(HttpStatusCode.OK, resendGenericResponse)
                    return@post
                }

                user.status == UserStatus.ACTIVE -> {
                    logger.info("User already confirmed: ${request.email}")
                    call.respond(HttpStatusCode.OK, resendGenericResponse)
                    return@post
                }

                user.status == UserStatus.DELETION_PENDING -> {
                    logger.warn("Resend confirmation skipped, account is being deleted: ${request.email}")
                    call.respond(HttpStatusCode.OK, resendGenericResponse)
                    return@post
                }

                user.status == UserStatus.SUSPENDED -> {
                    logger.warn("Resend confirmation skipped, account is suspended: ${request.email}")
                    call.respond(HttpStatusCode.OK, resendGenericResponse)
                    return@post
                }
            }

            val newCode = EmailService.generateConfirmationCode()
            val newExpiry = EmailService.getCodeExpiry()

            writeopiaDb.updateConfirmationCode(request.email, newCode, newExpiry)

            val emailSent = EmailService.sendConfirmationEmail(
                toEmail = request.email,
                code = newCode,
                userName = user.name
            )

            if (emailSent) {
                logger.info("Confirmation email resent to: ${request.email}")
                call.respond(HttpStatusCode.OK, resendGenericResponse)
            } else {
                logger.error("Failed to resend confirmation email to: ${request.email}")
                call.respond(
                    HttpStatusCode.InternalServerError,
                    EmailConfirmResponse(success = false, message = "Failed to send email")
                )
            }
        } catch (e: Exception) {
            logger.error("Error resending confirmation email: ${e.message}")
            e.printStackTrace()
            call.respond(
                HttpStatusCode.InternalServerError,
                EmailConfirmResponse(success = false, message = "An error occurred")
            )
        }
    }
}

/**
 * Response returned by `/api/auth/email/resend` regardless of whether the email belongs to an
 * unknown, pending, active or deletion-pending account. Keeping it identical prevents account
 * enumeration (CWE-203).
 */
internal val resendGenericResponse = EmailConfirmResponse(
    success = true,
    message = "If an account with this email needs confirmation, a confirmation email has been sent"
)


/**
 * Response returned by `/api/auth/register/email/send` whether or not the email already has an
 * account, so the endpoint can't be used for account enumeration (CWE-203).
 */
internal val registerCodeGenericResponse = EmailConfirmResponse(
    success = true,
    message = "If this email can be used to register, a verification code has been sent"
)

private val REGISTER_EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
