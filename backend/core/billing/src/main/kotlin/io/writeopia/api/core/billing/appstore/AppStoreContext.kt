package io.writeopia.api.core.billing.appstore

import io.ktor.client.HttpClient
import io.writeopia.api.core.billing.AccountTier
import io.writeopia.api.core.billing.appstore.model.AppStoreConfig
import io.writeopia.connection.wrWebClient
import io.writeopia.sql.WriteopiaDbBackend

/**
 * What [AppStoreBillingService] works with: the database, the App Store config, the client of the
 * calls to Apple ([wrWebClient] by default) and the clock.
 */
data class AppStoreContext(
    val db: WriteopiaDbBackend,
    val config: AppStoreConfig,
    val client: HttpClient = wrWebClient,
    val clock: () -> Long = System::currentTimeMillis,
) {
    internal val tiers = AccountTier(db, clock)
}
