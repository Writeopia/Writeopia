package io.writeopia.api.core.billing.googleplay

import io.ktor.client.HttpClient
import io.writeopia.api.core.billing.AccountTier
import io.writeopia.api.core.billing.googleplay.model.GooglePlayConfig
import io.writeopia.connection.wrWebClient
import io.writeopia.sql.WriteopiaDbBackend

/**
 * What [GooglePlayBillingService] works with: the database, the Play config, the client of the
 * calls to Google ([wrWebClient] by default) and the clock.
 */
data class GooglePlayContext(
    val db: WriteopiaDbBackend,
    val config: GooglePlayConfig = GooglePlayConfig(),
    val client: HttpClient = wrWebClient,
    val clock: () -> Long = System::currentTimeMillis,
) {
    internal val tiers = AccountTier(db, clock)
}
