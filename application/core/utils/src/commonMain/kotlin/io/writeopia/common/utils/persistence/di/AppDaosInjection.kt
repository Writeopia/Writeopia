package io.writeopia.common.utils.persistence.di

import io.writeopia.common.utils.persistence.daos.DocumentTagCommonDao
import io.writeopia.common.utils.persistence.daos.FolderCommonDao
import io.writeopia.common.utils.persistence.daos.NotesConfigurationCommonDao
import io.writeopia.common.utils.persistence.daos.TokenCommonDao
import io.writeopia.common.utils.persistence.daos.UserCommonDao
import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao
import io.writeopia.common.utils.persistence.daos.WorkspaceCommonDao

interface AppDaosInjection {
    fun provideConfigurationDao(): NotesConfigurationCommonDao

    fun provideFolderDao(): FolderCommonDao

    fun provideDocumentTagDao(): DocumentTagCommonDao

    fun provideUserDao(): UserCommonDao

    fun provideTokenDao(): TokenCommonDao

    fun provideWorkspaceDao(): WorkspaceCommonDao

    fun provideWebPresentationDao(): WebPresentationCommonDao
}
