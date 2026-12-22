package io.writeopia.account.di

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import io.writeopia.account.viewmodel.AccountMenuKmpViewModel
import io.writeopia.account.viewmodel.AiSettingsViewModel
import io.writeopia.account.viewmodel.AccountMenuViewModel
import io.writeopia.account.viewmodel.CloudAiUsageViewModel
import io.writeopia.account.viewmodel.SubscriptionViewModel
import io.writeopia.account.viewmodel.UserAddViewModel
import io.writeopia.account.viewmodel.UserEditViewModel
import io.writeopia.account.viewmodel.UserSearchViewModel
import io.writeopia.account.viewmodel.WorkspaceHeaderImagesViewModel
import io.writeopia.account.viewmodel.WorkspaceTagsViewModel
import io.writeopia.account.viewmodel.WorkspaceUsersViewModel
import androidx.compose.ui.text.intl.LocaleList
import io.writeopia.ai.AiClients
import io.writeopia.billing.di.BillingInjection
import kotlinx.datetime.TimeZone
import io.writeopia.ai.UiConfigurationAiProviderStore
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.core.configuration.di.UiConfigurationCoreInjector
import io.writeopia.di.LocalAiInjection
import io.writeopia.core.folders.di.DocumentTagsInjector
import io.writeopia.core.folders.usecase.VersionEasterEggUseCase
import io.writeopia.sdk.persistence.core.di.RepositoryInjector
import io.writeopia.core.folders.di.WorkspaceInjection
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.genai.di.GenAiInjection

class AccountMenuKmpInjector private constructor(
    private val workspaceInjection: WorkspaceInjection = WorkspaceInjection.singleton(),
    private val authCoreInjection: AuthCoreInjectionNeo = AuthCoreInjectionNeo.singleton(),
    private val genAiInjection: GenAiInjection? = GenAiInjection.singleton(),
    /** Null on the phones, which have no local AI. */
    private val localAiInjection: LocalAiInjection? = null,
) {

    @Composable
    fun provideAccountMenuViewModel(): AccountMenuViewModel =
        viewModel {
            AccountMenuKmpViewModel(
                authRepository = authCoreInjection.provideAuthRepository(),
                workspaceHandler = workspaceInjection.provideWorkspaceHandler(),
                authApi = authCoreInjection.provideAuthApi(),
                versionEasterEgg = VersionEasterEggUseCase(
                    documentRepository = RepositoryInjector.singleton().provideDocumentRepository(),
                    authRepository = authCoreInjection.provideAuthRepository(),
                ),
            )
        }

    @Composable
    fun provideWorkspaceUsersViewModel(
        workspaceId: String,
        workspaceName: String
    ): WorkspaceUsersViewModel =
        viewModel(key = "workspace_users_$workspaceId") {
            WorkspaceUsersViewModel(
                workspaceId = workspaceId,
                workspaceName = workspaceName,
                workspaceApi = workspaceInjection.provideWorkspaceApi(),
                authRepository = authCoreInjection.provideAuthRepository()
            )
        }

    @Composable
    fun provideUserSearchViewModel(
        workspaceId: String,
        workspaceName: String
    ): UserSearchViewModel =
        viewModel(key = "user_search_$workspaceId") {
            UserSearchViewModel(
                workspaceId = workspaceId,
                workspaceName = workspaceName,
                workspaceApi = workspaceInjection.provideWorkspaceApi(),
                authRepository = authCoreInjection.provideAuthRepository()
            )
        }

    @Composable
    fun provideUserAddViewModel(
        workspaceId: String,
        workspaceName: String,
        userId: String,
        userName: String,
        username: String
    ): UserAddViewModel =
        viewModel(key = "user_add_${workspaceId}_$userId") {
            UserAddViewModel(
                workspaceId = workspaceId,
                workspaceName = workspaceName,
                userId = userId,
                userName = userName,
                username = username,
                workspaceApi = workspaceInjection.provideWorkspaceApi(),
                authRepository = authCoreInjection.provideAuthRepository()
            )
        }

    @Composable
    fun provideUserEditViewModel(
        workspaceId: String,
        workspaceName: String,
        userId: String,
        userName: String,
        userEmail: String,
        currentRole: String
    ): UserEditViewModel =
        viewModel(key = "user_edit_${workspaceId}_$userId") {
            UserEditViewModel(
                workspaceId = workspaceId,
                workspaceName = workspaceName,
                userId = userId,
                userName = userName,
                userEmail = userEmail,
                currentRole = currentRole,
                workspaceApi = workspaceInjection.provideWorkspaceApi(),
                authRepository = authCoreInjection.provideAuthRepository()
            )
        }

    private fun provideAiClients(): AiClients =
        AiClients(
            localAiRepository = localAiInjection?.provideRepository(),
            genAiRepository = genAiInjection?.provideRepository(),
            authRepository = authCoreInjection.provideAuthRepository(),
            providerStore = UiConfigurationAiProviderStore(
                UiConfigurationCoreInjector.singleton().provideUiConfigurationRepository()
            ),
        )

    @Composable
    fun provideAiSettingsViewModel(): AiSettingsViewModel =
        viewModel {
            AiSettingsViewModel(
                aiClients = provideAiClients(),
                authRepository = authCoreInjection.provideAuthRepository(),
            )
        }

    @Composable
    fun provideCloudAiUsageViewModel(): CloudAiUsageViewModel =
        viewModel {
            val aiClients = provideAiClients()

            CloudAiUsageViewModel(
                genAiApi = genAiInjection?.provideGenAiApi(),
                isCloudAiAvailable = { aiClients.isCloudAiReady() }
            )
        }

    /** The subscription in the account settings: who pays it, and its cancellation. */
    @Composable
    fun provideSubscriptionViewModel(): SubscriptionViewModel =
        viewModel {
            val billingApi = BillingInjection.provideBillingApi()
            // The backend writes the end day in the device languages and time zone.
            val languages = { LocaleList.current.localeList.map { it.toLanguageTag() } }
            val timeZone = { TimeZone.currentSystemDefault().id }

            SubscriptionViewModel(
                read = { billingApi.subscription(languages(), timeZone()) },
                cancel = { billingApi.cancelSubscription(languages(), timeZone()) },
                readPayments = { billingApi.payments(languages(), timeZone()) },
                stripePageUrl = { billingApi.portal() },
            )
        }

    /** The header pictures of the current workspace, to delete them. */
    @Composable
    fun provideWorkspaceHeaderImagesViewModel(): WorkspaceHeaderImagesViewModel =
        viewModel {
            val aiClients = provideAiClients()
            val authRepository = authCoreInjection.provideAuthRepository()

            WorkspaceHeaderImagesViewModel(
                resolveHeaderImages = { aiClients.headerImages() },
                workspaceId = { authRepository.getWorkspace()?.id },
            )
        }

    /** The tag catalogue of the current workspace, to create, edit and delete tags. */
    @Composable
    fun provideWorkspaceTagsViewModel(): WorkspaceTagsViewModel =
        viewModel {
            val authRepository = authCoreInjection.provideAuthRepository()
            val documentsApi = workspaceInjection.provideDocumentsApi()

            WorkspaceTagsViewModel(
                tagRepository = DocumentTagsInjector.singleton().provideDocumentTagRepository(),
                workspaceId = { (authRepository.getWorkspace() ?: Workspace.disconnectedWorkspace()).id },
                sendTags = documentsApi::sendTags,
            )
        }

    companion object {
        private var instance: AccountMenuKmpInjector? = null

        fun singleton(): AccountMenuKmpInjector = instance ?: AccountMenuKmpInjector().also {
            instance = it
        }
    }
}
