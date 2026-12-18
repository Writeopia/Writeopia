package io.writeopia.workspaceassistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.WorkspaceInterviewRequest
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sdk.models.utils.ResultData
import kotlin.coroutines.cancellation.CancellationException

/** The next step of the workspace interview, decided by the cloud AI. */
fun interface WorkspaceInterviewApi {
    suspend fun next(answers: List<InterviewAnswer>, languages: List<String>): ResultData<WorkspaceInterviewResponse>
}

class WorkspaceInterviewException(message: String) : Exception(message)

/** The backend's AI service: `POST /api/ai/workspace-interview/next`. */
class KtorWorkspaceInterviewApi(
    private val clientProvider: () -> HttpClient,
    private val baseUrl: String,
) : WorkspaceInterviewApi {

    override suspend fun next(
        answers: List<InterviewAnswer>,
        languages: List<String>
    ): ResultData<WorkspaceInterviewResponse> = try {
        val response = clientProvider().post("$baseUrl/${EndPoints.aiWorkspaceInterview()}") {
            contentType(ContentType.Application.Json)
            setBody(WorkspaceInterviewRequest(answers, languages))
        }
        val body = runCatching { response.body<WorkspaceInterviewResponse>() }.getOrNull()

        if (response.status.isSuccess() && body != null && (body.question != null || body.summary != null)) {
            ResultData.Complete(body)
        } else {
            ResultData.Error(WorkspaceInterviewException(body?.error ?: "Workspace interview failed (${response.status})"))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ResultData.Error(e)
    }
}
