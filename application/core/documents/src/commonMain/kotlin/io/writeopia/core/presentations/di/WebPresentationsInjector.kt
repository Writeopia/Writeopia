package io.writeopia.core.presentations.di

import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao
import io.writeopia.core.presentations.WebPresentationsRepository
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector

/** The local copies of the published presentations, on the database of each platform. */
expect fun webPresentationDao(): WebPresentationCommonDao

/**
 * Needs only the connection and the database, not the workspace injection, so a background
 * worker (Android's `PresentationJobWorker`) can use it in a process no screen opened.
 */
object WebPresentationsInjector {
    private val api by lazy {
        WebPresentationsApi(
            // Read on each request: the client changes on sign out.
            clientProvider = { WriteopiaConnectionInjector.singleton().httpClient() },
            baseUrl = WriteopiaConnectionInjector.getBaseUrl(),
        )
    }

    private val repository by lazy { WebPresentationsRepository(webPresentationDao(), api) }

    fun provideApi(): WebPresentationsApi = api

    fun provideRepository(): WebPresentationsRepository = repository
}
