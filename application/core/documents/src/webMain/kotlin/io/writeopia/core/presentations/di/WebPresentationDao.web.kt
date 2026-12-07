package io.writeopia.core.presentations.di

import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao
import io.writeopia.core.presentations.InMemoryWebPresentationDao

actual fun webPresentationDao(): WebPresentationCommonDao = InMemoryWebPresentationDao()
