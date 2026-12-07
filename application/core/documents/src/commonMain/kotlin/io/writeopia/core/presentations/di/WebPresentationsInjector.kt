package io.writeopia.core.presentations.di

import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao
import io.writeopia.core.folders.di.WorkspaceInjection
import io.writeopia.core.presentations.WebPresentationsRepository

/** The local copies of the published presentations, on the database of each platform. */
expect fun webPresentationDao(): WebPresentationCommonDao

object WebPresentationsInjector {
    private val repository by lazy {
        WebPresentationsRepository(webPresentationDao(), WorkspaceInjection.singleton().provideWebPresentationsApi())
    }

    fun provideRepository(): WebPresentationsRepository = repository
}
