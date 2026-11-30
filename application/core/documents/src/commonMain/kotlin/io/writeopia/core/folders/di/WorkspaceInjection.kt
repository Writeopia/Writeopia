package io.writeopia.core.folders.di

import io.writeopia.core.presentations.api.PresentationsApi
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.auth.core.data.WorkspaceApi
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.auth.core.manager.WorkspaceHandler
import io.writeopia.core.configuration.di.AppConfigurationInjector
import io.writeopia.core.folders.api.DocumentsApi
import io.writeopia.core.folders.api.MediaApi
import io.writeopia.core.folders.image.CloudImageUploader
import io.writeopia.core.folders.repository.folder.DocumentLoadUseCase
import io.writeopia.ui.image.ImageUploader
import io.writeopia.core.folders.sync.ConfigFileWatcher
import io.writeopia.core.folders.sync.DocumentSyncService
import io.writeopia.core.folders.sync.DocumentMerger
import io.writeopia.core.folders.sync.DocumentTagConflictHandler
import io.writeopia.core.folders.sync.FolderConflictHandler
import io.writeopia.core.folders.sync.FolderSync
import io.writeopia.core.folders.sync.ImageSync
import io.writeopia.core.folders.sync.WorkspaceSync
import io.writeopia.core.folders.sync.createConfigFileWatcher
import kotlinx.serialization.json.Json
import io.writeopia.di.AppConnectionInjection
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import io.writeopia.sdk.persistence.core.di.RepositoryInjector

class WorkspaceInjection private constructor(
    private val authCoreInjection: AuthCoreInjectionNeo = AuthCoreInjectionNeo.singleton(),
    private val appConnectionInjection: AppConnectionInjection = AppConnectionInjection.singleton(),
    private val repositoryInjection: RepositoryInjector = RepositoryInjector.singleton(),
    private val appConfigurationInjector: AppConfigurationInjector =
        AppConfigurationInjector.singleton(),
) {
    // Always get fresh connection to handle logout/login scenarios
    private fun connectionInjector() = WriteopiaConnectionInjector.singleton()

    fun provideWorkspaceApi() =
        WorkspaceApi(connectionInjector().httpClient(), connectionInjector().baseUrl())

    private var configFileWatcher: ConfigFileWatcher? = null

    private fun provideConfigFileWatcher(): ConfigFileWatcher =
        configFileWatcher ?: createConfigFileWatcher(Json { ignoreUnknownKeys = true }).also {
            configFileWatcher = it
        }

    fun provideWorkspaceHandler(): WorkspaceHandler =
        WorkspaceHandlerImpl(
            authRepository = authCoreInjection.provideAuthRepository(),
            workspaceApi = provideWorkspaceApi(),
            workspaceSync = provideWorkspaceSync(),
            workspaceConfigRepository = appConfigurationInjector.provideNotesConfigurationRepository(),
            configFileWatcher = provideConfigFileWatcher()
        )

    fun provideWorkspaceSync(): WorkspaceSync {
        val documentRepo = repositoryInjection.provideDocumentRepository()
        val folderRepo = FoldersInjector.singleton().provideFoldersRepository()
        val tagRepo = DocumentTagsInjector.singleton().provideDocumentTagRepository()
        return WorkspaceSync(
            folderRepository = folderRepo,
            documentRepository = documentRepo,
            documentsApi = provideDocumentsApi(),
            documentSyncService = provideDocumentSyncService(),
            folderConflictHandler = FolderConflictHandler(
                folderRepository = folderRepo
            ),
            imageSync = ImageSync(
                connectionInjector().httpClient(),
                connectionInjector().baseUrl(),
                repositoryInjection.provideDocumentRepository()
            ),
            documentTagRepository = tagRepo,
            documentTagConflictHandler = DocumentTagConflictHandler(tagRepo),
        )
    }

    /** Syncs one folder with the backend, like the folder screen does when it opens. */
    fun provideFolderSync(): FolderSync {
        val documentRepo = repositoryInjection.provideDocumentRepository()
        val folderRepo = FoldersInjector.singleton().provideFoldersRepository()
        val tagRepo = DocumentTagsInjector.singleton().provideDocumentTagRepository()
        return FolderSync(
            documentRepository = documentRepo,
            documentsApi = provideDocumentsApi(),
            documentSyncService = provideDocumentSyncService(),
            folderConflictHandler = FolderConflictHandler(folderRepository = folderRepo),
            folderRepository = folderRepo,
            authRepository = authCoreInjection.provideAuthRepository(),
            documentTagRepository = tagRepo,
            documentTagConflictHandler = DocumentTagConflictHandler(tagRepo),
        )
    }

    /** The step-level sync the folder and workspace syncs send and receive documents through. */
    fun provideDocumentSyncService(): DocumentSyncService = DocumentSyncService(
        documentRepository = repositoryInjection.provideDocumentRepository(),
        syncApi = { request -> connectionInjector().storyStepSyncApi().syncStorySteps(request) },
        documentsApi = provideDocumentsApi(),
    )

    fun provideDocumentsApi(): DocumentsApi = DocumentsApi(
        connectionInjector().httpClient(),
        connectionInjector().baseUrl()
    )

    fun provideWebPresentationsApi(): WebPresentationsApi = WebPresentationsApi(
        clientProvider = { connectionInjector().httpClient() },
        baseUrl = connectionInjector().baseUrl()
    )

    fun providePresentationsApi(): PresentationsApi = PresentationsApi(
        clientProvider = { connectionInjector().httpClient() },
        baseUrl = connectionInjector().baseUrl()
    )

    fun provideMediaApi(): MediaApi = MediaApi(
        connectionInjector().httpClient(),
        connectionInjector().baseUrl()
    )

    fun provideImageUploader(): ImageUploader = CloudImageUploader(
        mediaApi = provideMediaApi(),
        authRepository = authCoreInjection.provideAuthRepository()
    )

    private fun provideDocumentMerger(): DocumentMerger = DocumentMerger()

    fun provideDocumentLoadUseCase(): DocumentLoadUseCase = DocumentLoadUseCase(
        documentRepository = repositoryInjection.provideDocumentRepository(),
        documentsApi = provideDocumentsApi(),
        documentMerger = provideDocumentMerger(),
        authRepository = authCoreInjection.provideAuthRepository()
    )

    companion object {
        private var instance: WorkspaceInjection? = null

        fun singleton() = instance ?: WorkspaceInjection().also {
            instance = it
        }
    }
}
