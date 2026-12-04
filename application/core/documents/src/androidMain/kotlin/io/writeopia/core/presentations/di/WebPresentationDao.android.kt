package io.writeopia.core.presentations.di

import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao
import io.writeopia.persistence.room.injection.AppRoomDaosInjection

actual fun webPresentationDao(): WebPresentationCommonDao =
    AppRoomDaosInjection.singleton().provideWebPresentationDao()
