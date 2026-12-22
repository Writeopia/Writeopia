package io.writeopia.core.presentations.di

import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao
import io.writeopia.sqldelight.dao.WebPresentationSqlDelightDao
import io.writeopia.sqldelight.di.WriteopiaDbInjector

actual fun webPresentationDao(): WebPresentationCommonDao =
    WebPresentationSqlDelightDao(WriteopiaDbInjector.singleton()?.database)
