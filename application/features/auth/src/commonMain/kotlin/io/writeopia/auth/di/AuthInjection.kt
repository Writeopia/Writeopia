package io.writeopia.auth.di

import io.writeopia.sdk.models.utils.ResultData

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.billing.BillingApi
import io.writeopia.billing.di.BillingInjection
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.auth.email.EmailConfirmationPurpose
import io.writeopia.auth.email.EmailConfirmationViewModel
import io.writeopia.auth.forgotpassword.ForgotPasswordViewModel
import io.writeopia.auth.menu.AuthMenuViewModel
import io.writeopia.auth.paywall.PaywallViewModel
import io.writeopia.auth.register.RegisterViewModel
import io.writeopia.auth.register.ResetPasswordViewModel
import io.writeopia.auth.spacechoice.LocalFolderSetupViewModel
import io.writeopia.auth.workspace.ChooseWorkspaceViewModel
import io.writeopia.auth.workspace.WorkspaceSyncViewModel
import io.writeopia.auth.core.data.WorkspaceApi
import io.writeopia.core.configuration.di.AppConfigurationInjector
import io.writeopia.core.configuration.repository.ConfigurationRepository
import io.writeopia.core.folders.di.FoldersInjector
import io.writeopia.core.folders.di.WorkspaceInjection
import io.writeopia.core.folders.repository.folder.FolderRepository
import io.writeopia.core.folders.repository.folder.NotesUseCase
import io.writeopia.di.AppConnectionInjection
import io.writeopia.di.LocalAiInjection
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import io.writeopia.sdk.persistence.core.di.RepositoryInjector
import io.writeopia.sdk.repository.DocumentRepository

class AuthInjection private constructor(
    private val appConfigurationInjector: AppConfigurationInjector =
        AppConfigurationInjector.singleton(),
    private val repositoryInjection: RepositoryInjector = RepositoryInjector.singleton(),
    private val authCoreInjection: AuthCoreInjectionNeo = AuthCoreInjectionNeo.singleton(),
    private val localAiInjection: LocalAiInjection = LocalAiInjection.singleton(),
    private val appConnectionInjection: AppConnectionInjection = AppConnectionInjection.singleton(),
    private val connectionInjector: WriteopiaConnectionInjector =
        WriteopiaConnectionInjector.singleton(),
) {

    fun provideWorkspaceApi() =
        WorkspaceApi(
            clientProvider = { WriteopiaConnectionInjector.singleton().httpClient() },
            baseUrl = WriteopiaConnectionInjector.singleton().baseUrl()
        )

    /**
     * Signs the online account out on this device, like the paywall's sign out, without checking
     * the subscription first. Calls [onSignedOut] once done, or [onFailed] when the session could
     * not be ended, in which case nothing has changed on this device.
     */
    internal suspend fun signOut(onFailed: () -> Unit, onSignedOut: () -> Unit) {
        val authRepository = authCoreInjection.provideAuthRepository()
        if (authRepository.logout() is ResultData.Complete) {
            authRepository.unselectAllWorkspaces()
            onSignedOut()
        } else {
            onFailed()
        }
    }

    @Composable
    internal fun provideRegisterViewModel(
        authRepository: AuthRepository = authCoreInjection.provideAuthRepository(),
        authApi: AuthApi = authCoreInjection.provideAuthApi()
    ): RegisterViewModel = viewModel { RegisterViewModel(authRepository, authApi) }

    @Composable
    internal fun provideEmailConfirmationViewModel(
        authRepository: AuthRepository = authCoreInjection.provideAuthRepository(),
        authApi: AuthApi = authCoreInjection.provideAuthApi()
    ): EmailConfirmationViewModel = viewModel { EmailConfirmationViewModel(authRepository, authApi) }

    /**
     * Sign-up's email verification. Scoped to [owner], the auth navigation graph, so the email
     * screen, the code screen and the register screen share the verified email and code.
     */
    @Composable
    internal fun provideRegistrationEmailViewModel(
        owner: ViewModelStoreOwner,
        authRepository: AuthRepository = authCoreInjection.provideAuthRepository(),
        authApi: AuthApi = authCoreInjection.provideAuthApi()
    ): EmailConfirmationViewModel = viewModel(viewModelStoreOwner = owner, key = REGISTRATION_EMAIL_KEY) {
        EmailConfirmationViewModel(authRepository, authApi, EmailConfirmationPurpose.REGISTRATION)
    }

    @Composable
    internal fun providePaywallViewModel(
        authRepository: AuthRepository = authCoreInjection.provideAuthRepository(),
        authApi: AuthApi = authCoreInjection.provideAuthApi(),
        billingApi: BillingApi = BillingInjection.provideBillingApi(),
    ): PaywallViewModel = viewModel { PaywallViewModel(authRepository, authApi, billingApi) }

    @Composable
    internal fun provideResetPasswordViewModel(
        authApi: AuthApi = authCoreInjection.provideAuthApi(),
    ): ResetPasswordViewModel = viewModel { ResetPasswordViewModel(authApi) }

    @Composable
    internal fun provideForgotPasswordViewModel(
        authApi: AuthApi = authCoreInjection.provideAuthApi(),
        authRepository: AuthRepository = authCoreInjection.provideAuthRepository()
    ): ForgotPasswordViewModel = viewModel { ForgotPasswordViewModel(authApi, authRepository) }

    @Composable
    fun provideAuthMenuViewModel(
        authManager: AuthRepository = authCoreInjection.provideAuthRepository(),
        authApi: AuthApi = authCoreInjection.provideAuthApi()
    ): AuthMenuViewModel = viewModel {
        AuthMenuViewModel(
            authRepository = authManager,
            authApi = authApi,
            configRepository = appConfigurationInjector.provideNotesConfigurationRepository(),
            notesUseCase = provideNotesUseCase(),
            localAiRepository = localAiInjection.provideRepository(),
        )
    }

    @Composable
    fun provideChooseWorkspaceViewModel(): ChooseWorkspaceViewModel = viewModel {
        ChooseWorkspaceViewModel(
            authRepository = authCoreInjection.provideAuthRepository(),
            workspaceApi = provideWorkspaceApi(),
            configRepository = appConfigurationInjector.provideNotesConfigurationRepository(),
            notesUseCase = provideNotesUseCase(),
            localAiRepository = localAiInjection.provideRepository(),
        )
    }

    @Composable
    fun provideWorkspaceSyncViewModel(): WorkspaceSyncViewModel = viewModel {
        WorkspaceSyncViewModel(
            authRepository = authCoreInjection.provideAuthRepository(),
            workspaceSync = WorkspaceInjection.singleton().provideWorkspaceSync(),
        )
    }

    @Composable
    internal fun provideLocalFolderSetupViewModel(): LocalFolderSetupViewModel = viewModel {
        LocalFolderSetupViewModel(
            authRepository = authCoreInjection.provideAuthRepository(),
            workspaceConfigRepository = appConfigurationInjector.provideNotesConfigurationRepository(),
        )
    }

    private fun provideNotesUseCase(
        documentRepository: DocumentRepository = provideDocumentRepository(),
        configurationRepository: ConfigurationRepository =
            appConfigurationInjector.provideNotesConfigurationRepository(),
        folderRepository: FolderRepository = FoldersInjector.singleton().provideFoldersRepository(),
    ): NotesUseCase =
        NotesUseCase.singleton(
            documentRepository,
            configurationRepository,
            folderRepository,
        )

    private fun provideDocumentRepository(): DocumentRepository =
        repositoryInjection.provideDocumentRepository()

    companion object {
        private const val REGISTRATION_EMAIL_KEY = "registration_email"

        private var instance: AuthInjection? = null

        fun singleton() = instance ?: AuthInjection().also {
            instance = it
        }
    }
}
