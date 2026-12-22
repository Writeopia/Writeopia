package io.writeopia.presentationassistant

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.intl.LocaleList
import androidx.lifecycle.viewmodel.compose.viewModel
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.core.presentations.di.WebPresentationsInjector
import io.writeopia.core.presentations.jobs.PresentationJobs
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector

object PresentationAssistantInjector {

    /** The assistant of a presentation that will go in [folderId] (the folder open on "+"). */
    @Composable
    fun provideViewModel(folderId: String): PresentationAssistantViewModel = viewModel(key = "presentation-assistant-$folderId") {
        val connection = WriteopiaConnectionInjector.singleton()
        val authRepository = AuthCoreInjectionNeo.singleton().provideAuthRepository()
        val presentationsApi = WebPresentationsInjector.provideApi()

        PresentationAssistantViewModel(
            api = KtorPresentationInterviewApi(clientProvider = { connection.httpClient() }, baseUrl = connection.baseUrl()),
            currentWorkspace = { authRepository.getWorkspace()?.id ?: Workspace.disconnectedWorkspace().id },
            startJob = { workspaceId, title, brief ->
                when (
                    val started = presentationsApi.startFromBrief(
                        workspaceId = workspaceId,
                        title = title,
                        brief = brief,
                        folderId = folderId,
                    )
                ) {
                    is ResultData.Complete -> ResultData.Complete(StartedJob(workspaceId, started.data.id))
                    is ResultData.Error -> ResultData.Error(started.exception)
                    else -> ResultData.Error()
                }
            },
            follower = PresentationJobs.follower(),
            link = presentationsApi::link,
            languageTags = { LocaleList.current.localeList.map { it.toLanguageTag() } },
        )
    }
}
