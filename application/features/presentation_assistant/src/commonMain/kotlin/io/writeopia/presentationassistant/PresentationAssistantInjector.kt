package io.writeopia.presentationassistant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.intl.LocaleList
import androidx.lifecycle.viewmodel.compose.viewModel
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.core.presentations.di.WebPresentationsInjector
import io.writeopia.core.presentations.jobs.PresentationJobs
import io.writeopia.localpresentations.LocalPresentationsConnection
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector

object PresentationAssistantInjector {

    /** The assistant of a presentation that will go in [folderId] (the folder open on "+"). */
    @Composable
    fun provideViewModel(
        folderId: String,
        ais: AvailableAis
    ): PresentationAssistantViewModel = viewModel(key = "presentation-assistant-$folderId") {
        val connection = WriteopiaConnectionInjector.singleton()
        val authRepository = AuthCoreInjectionNeo.singleton().provideAuthRepository()
        val presentationsApi = WebPresentationsInjector.provideApi()

        val currentWorkspace: suspend () -> String = {
            authRepository.getWorkspace()?.id ?: Workspace.disconnectedWorkspace().id
        }
        val cloud = CloudPresentationMaker(
            api = KtorPresentationInterviewApi(clientProvider = { connection.httpClient() }, baseUrl = connection.baseUrl()),
            currentWorkspace = currentWorkspace,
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
        val local = LocalPresentationsConnection.presentations?.let { library ->
            LocalPresentationMaker(library, folderId, currentWorkspace)
        }
        val choice = LocalPresentationsConnection.choice

        PresentationAssistantViewModel(
            // The local AI is offered without a model only where there is no cloud, to say how to set it up.
            makers = listOfNotNull(cloud.takeIf { ais.hasCloud }, local.takeIf { ais.hasLocal || !ais.hasCloud }).ifEmpty { listOf(cloud) },
            remembered = PresentationAi.entries.firstOrNull { it.name == choice?.ai },
            remember = { choice?.ai = it.name },
        )
    }

    /** What can make a presentation now. */
    class AvailableAis(val hasCloud: Boolean, val hasLocal: Boolean)

    /** Null while it is being found out. */
    @Composable
    fun rememberAvailableAis(): AvailableAis? {
        var ais by remember { mutableStateOf<AvailableAis?>(null) }
        LaunchedEffect(Unit) {
            val workspace = AuthCoreInjectionNeo.singleton().provideAuthRepository().getWorkspace()
            ais = AvailableAis(
                hasCloud = workspace != null && workspace.id != Workspace.disconnectedWorkspace().id,
                hasLocal = LocalPresentationsConnection.presentations?.ai() != null,
            )
        }
        return ais
    }
}
