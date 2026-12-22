@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.core.email

import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime

/** The emails of auth. Their words are in src/main/resources/emails/ (see [EmailTemplate]). */
object EmailService {
    internal const val CONFIRMATION = "confirmation"
    internal const val REGISTRATION_CODE = "registration_code"
    internal const val PASSWORD_RESET = "password_reset"
    internal const val ACCOUNT_DELETED = "account_deleted"

    fun generateConfirmationCode(): String {
        return Random.nextInt(100000, 999999).toString()
    }

    fun getCodeExpiry(): Long {
        return Clock.System.now().plus(15.minutes).toEpochMilliseconds()
    }

    suspend fun sendConfirmationEmail(
        toEmail: String,
        code: String,
        userName: String
    ): Boolean =
        mailgunSender.sendTemplate(CONFIRMATION, toEmail, mapOf("name" to userName, "code" to code))

    /**
     * Sent before an account exists, to prove the person signing up owns [toEmail]. There is no
     * name to greet yet, since the account details are only collected after verification.
     */
    suspend fun sendRegistrationCodeEmail(toEmail: String, code: String): Boolean =
        mailgunSender.sendTemplate(REGISTRATION_CODE, toEmail, mapOf("code" to code))

    suspend fun sendPasswordResetEmail(
        toEmail: String,
        code: String,
        userName: String
    ): Boolean =
        mailgunSender.sendTemplate(PASSWORD_RESET, toEmail, mapOf("name" to userName, "code" to code))

    /**
     * Sent only after the account-deletion saga has confirmed the user's data (workspaces,
     * documents, media) is gone AND the user_entity row itself has been hard-deleted - see
     * AccountDeletionService.checkAndFinalize. Routed through the account-deletion-finalized
     * Pub/Sub topic (transactional outbox + Debezium) rather than called in-process right
     * after the delete, specifically so a crash or Mailgun failure here doesn't silently drop
     * the email - Pub/Sub redelivers the finalized event until this call succeeds.
     */
    suspend fun sendAccountDeletionCompleteEmail(
        toEmail: String,
        userName: String
    ): Boolean =
        mailgunSender.sendTemplate(ACCOUNT_DELETED, toEmail, mapOf("name" to userName))
}
