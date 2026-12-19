package io.writeopia.workspaceassistant

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.intl.LocaleList
import androidx.lifecycle.viewmodel.compose.viewModel
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.common.utils.persistence.daos.WorkspaceInterviewCommonDao
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** The interview of each user, on the database of the platform. */
expect fun workspaceInterviewDao(): WorkspaceInterviewCommonDao

object WorkspaceAssistantInjector {

    private val repository by lazy { WorkspaceInterviewRepository(workspaceInterviewDao()) }

    @OptIn(ExperimentalTime::class)
    @Composable
    fun provideViewModel(): WorkspaceAssistantViewModel = viewModel {
        val connection = WriteopiaConnectionInjector.singleton()
        val authRepository = AuthCoreInjectionNeo.singleton().provideAuthRepository()
        val api = KtorWorkspaceInterviewApi(clientProvider = { connection.httpClient() }, baseUrl = connection.baseUrl())

        WorkspaceAssistantViewModel(
            repository = repository,
            api = api,
            userId = { authRepository.getUser().id },
            createWorkspace = { name, structure ->
                when (val created = api.create(name, structure)) {
                    is ResultData.Complete -> ResultData.Complete(Unit)
                    is ResultData.Error -> ResultData.Error(created.exception)
                    else -> ResultData.Error()
                }
            },
            languageTags = { LocaleList.current.localeList.map { it.toLanguageTag() } },
            now = { Clock.System.now().toEpochMilliseconds() },
        )
    }
}
