package io.writeopia.presentationassistant

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.intl.LocaleList
import androidx.lifecycle.viewmodel.compose.viewModel
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.core.folders.di.WorkspaceInjection
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector

object PresentationAssistantInjector {

    /** The assistant of a presentation that will go in [folderId] (the folder open on "+"). */
    @Composable
    fun provideViewModel(folderId: String): PresentationAssistantViewModel = viewModel(key = "presentation-assistant-$folderId") {
        val connection = WriteopiaConnectionInjector.singleton()
        val authRepository = AuthCoreInjectionNeo.singleton().provideAuthRepository()
        val presentationsApi = WorkspaceInjection.singleton().provideWebPresentationsApi()

        PresentationAssistantViewModel(
            api = KtorPresentationInterviewApi(clientProvider = { connection.httpClient() }, baseUrl = connection.baseUrl()),
            generate = { title, brief, onStage ->
                val workspaceId = authRepository.getWorkspace()?.id ?: Workspace.disconnectedWorkspace().id
                when (
                    val made = presentationsApi.generateFromBrief(
                        workspaceId = workspaceId,
                        title = title,
                        brief = brief,
                        folderId = folderId,
                        onStage = onStage,
                    )
                ) {
                    is ResultData.Complete -> ResultData.Complete(MadePresentation(made.data.title, made.data.url))
                    is ResultData.Error -> ResultData.Error(made.exception)
                    else -> ResultData.Error()
                }
            },
            languageTags = { LocaleList.current.localeList.map { it.toLanguageTag() } },
        )
    }
}
