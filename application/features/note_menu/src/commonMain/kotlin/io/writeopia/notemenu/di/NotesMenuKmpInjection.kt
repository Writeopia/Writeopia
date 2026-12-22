package io.writeopia.notemenu.di

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import io.writeopia.LocalAiRepository
import io.writeopia.ai.AiClients
import io.writeopia.ai.UiConfigurationAiProviderStore
import io.writeopia.core.configuration.di.UiConfigurationCoreInjector
import io.writeopia.genai.di.GenAiInjection
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.core.configuration.di.AppConfigurationInjector
import io.writeopia.core.configuration.repository.ConfigurationRepository
import io.writeopia.core.folders.api.DocumentsApi
import io.writeopia.core.folders.di.DocumentTagsInjector
import io.writeopia.core.folders.di.FoldersInjector
import io.writeopia.core.folders.di.WorkspaceInjection
import io.writeopia.core.folders.repository.folder.FolderRepository
import io.writeopia.core.folders.repository.folder.NotesUseCase
import io.writeopia.core.folders.sync.DocumentSyncService
import io.writeopia.core.folders.sync.DocumentTagConflictHandler
import io.writeopia.core.folders.sync.EventSync
import io.writeopia.core.folders.sync.FolderConflictHandler
import io.writeopia.core.folders.sync.FolderSync
import io.writeopia.di.AppConnectionInjection
import io.writeopia.di.LocalAiInjection
import io.writeopia.notemenu.viewmodel.ChooseNoteKmpViewModel
import io.writeopia.notemenu.viewmodel.ChooseNoteViewModel
import io.writeopia.notemenu.viewmodel.FolderStateController
import io.writeopia.notemenu.viewmodel.PresentationEditViewModel
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import io.writeopia.sdk.persistence.core.di.RepositoryInjector
import io.writeopia.sdk.repository.DocumentRepository
import io.writeopia.ui.keyboard.KeyboardEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class NotesMenuKmpInjection private constructor(
    private val appConfigurationInjector: AppConfigurationInjector =
        AppConfigurationInjector.singleton(),
    private val authCoreInjection: AuthCoreInjectionNeo = AuthCoreInjectionNeo.singleton(),
    private val repositoryInjection: RepositoryInjector = RepositoryInjector.singleton(),
    private val selectionState: StateFlow<Boolean>,
    private val keyboardEventFlow: Flow<KeyboardEvent>,
    private val appConnectionInjection: AppConnectionInjection = AppConnectionInjection.singleton(),
    private val localAiInjection: LocalAiInjection? = null,
    private val genAiInjection: GenAiInjection? = GenAiInjection.singleton(),
) : NotesMenuInjection {
    // Always get fresh connection to handle logout/login scenarios
    private fun connectionInjector() = WriteopiaConnectionInjector.singleton()

    private fun provideDocumentRepository(): DocumentRepository =
        repositoryInjection.provideDocumentRepository()

    private fun provideFolderRepository() = FoldersInjector.singleton().provideFoldersRepository()

    fun provideNotesUseCase(
        documentRepository: DocumentRepository = provideDocumentRepository(),
        configurationRepository: ConfigurationRepository =
            appConfigurationInjector.provideNotesConfigurationRepository(),
        folderRepository: FolderRepository = provideFolderRepository()
    ): NotesUseCase =
        NotesUseCase.singleton(
            documentRepository,
            configurationRepository,
            folderRepository,
        )

    private fun provideFolderStateController(): FolderStateController =
        FolderStateController.singleton(
            provideNotesUseCase(),
            authCoreInjection.provideAuthRepository(),
            provideDocumentsApi()
        )

    private fun provideDocumentsApi() =
        DocumentsApi(connectionInjector().httpClient(), connectionInjector().baseUrl())

    private fun provideDocumentSync(): FolderSync {
        val documentRepository = repositoryInjection.provideDocumentRepository()
        val folderRepository = provideFolderRepository()
        val tagRepository = DocumentTagsInjector.singleton().provideDocumentTagRepository()

        return FolderSync(
            documentRepository = documentRepository,
            documentsApi = provideDocumentsApi(),
            documentSyncService = DocumentSyncService(
                documentRepository = documentRepository,
                syncApi = { request -> connectionInjector().storyStepSyncApi().syncStorySteps(request) },
                documentsApi = provideDocumentsApi(),
            ),
            folderConflictHandler = FolderConflictHandler(
                folderRepository = folderRepository
            ),
            folderRepository = folderRepository,
            authRepository = authCoreInjection.provideAuthRepository(),
            documentTagRepository = tagRepository,
            documentTagConflictHandler = DocumentTagConflictHandler(tagRepository),
        )
    }

    private fun provideEventSync(): EventSync =
        EventSync(
            documentRepository = repositoryInjection.provideDocumentRepository(),
            folderRepository = provideFolderRepository(),
            authRepository = authCoreInjection.provideAuthRepository(),
            documentsApi = provideDocumentsApi()
        )

    private fun provideChooseKmpNoteViewModel(
        notesNavigation: NotesNavigation,
        notesUseCase: NotesUseCase = provideNotesUseCase(),
        notesConfig: ConfigurationRepository =
            appConfigurationInjector.provideNotesConfigurationRepository(),
        localAiRepository: LocalAiRepository? = localAiInjection?.provideRepository()
    ): ChooseNoteKmpViewModel =
        ChooseNoteKmpViewModel(
            aiClients = AiClients(
                localAiRepository = localAiRepository,
                genAiRepository = genAiInjection?.provideRepository(),
                authRepository = authCoreInjection.provideAuthRepository(),
                providerStore = UiConfigurationAiProviderStore(
                    UiConfigurationCoreInjector.singleton().provideUiConfigurationRepository()
                ),
            ),
            notesUseCase = notesUseCase,
            notesConfig = notesConfig,
            authRepository = authCoreInjection.provideAuthRepository(),
            documentsApi = provideDocumentsApi(),
            documentSyncService = WorkspaceInjection.singleton().provideDocumentSyncService(),
            localAiRepository = localAiRepository,
            selectionState = selectionState,
            notesNavigation = notesNavigation,
            documentTagRepository = DocumentTagsInjector.singleton().provideDocumentTagRepository(),
            folderController = provideFolderStateController(),
            keyboardEventFlow = keyboardEventFlow,
            workspaceConfigRepository = appConfigurationInjector.provideWorkspaceConfigRepository(),
            folderSync = provideDocumentSync(),
            eventSync = provideEventSync(),
            workspaceSync = WorkspaceInjection.singleton().provideWorkspaceSync(),
            webPresentationsApi = WorkspaceInjection.singleton().provideWebPresentationsApi(),
        )

    @Composable
    override fun provideChooseNoteViewModel(
        notesNavigation: NotesNavigation
    ): ChooseNoteViewModel =
        viewModel {
            provideChooseKmpNoteViewModel(notesNavigation)
        }

    @Composable
    override fun providePresentationEditViewModel(): PresentationEditViewModel =
        viewModel {
            val authRepository = authCoreInjection.provideAuthRepository()
            PresentationEditViewModel(
                api = WorkspaceInjection.singleton().provideWebPresentationsApi(),
                workspaceId = { authRepository.getWorkspace()?.id ?: Workspace.disconnectedWorkspace().id },
            )
        }

    companion object {
        private var instanceMobile: NotesMenuKmpInjection? = null
        private var instanceDesktop: NotesMenuKmpInjection? = null

        fun mobile() = instanceMobile ?: NotesMenuKmpInjection(
            selectionState = MutableStateFlow(false),
            keyboardEventFlow = MutableStateFlow(KeyboardEvent.IDLE)
        ).also {
            instanceMobile = it
        }

        fun desktop(
            selectionState: StateFlow<Boolean>,
            keyboardEventFlow: Flow<KeyboardEvent>,
            localAiInjection: LocalAiInjection = LocalAiInjection.singleton(),
        ) = instanceDesktop ?: NotesMenuKmpInjection(
            selectionState = selectionState,
            keyboardEventFlow = keyboardEventFlow,
            localAiInjection = localAiInjection,
        ).also {
            instanceDesktop = it
        }

        /**
         * Not cached: each desktop tab gets its own, with the keys that reach only that tab, so
         * a shortcut doesn't act on the notes of a tab out of sight.
         */
        fun desktopForTab(
            selectionState: StateFlow<Boolean>,
            keyboardEventFlow: Flow<KeyboardEvent>,
            localAiInjection: LocalAiInjection = LocalAiInjection.singleton(),
        ) = NotesMenuKmpInjection(
            selectionState = selectionState,
            keyboardEventFlow = keyboardEventFlow,
            localAiInjection = localAiInjection,
        )
    }
}
