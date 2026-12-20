package io.writeopia.workspaceassistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.writeopia.app.dto.ai.CreateWorkspaceFromInterviewRequest
import io.writeopia.app.dto.ai.CreateWorkspaceFromInterviewResponse
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.WorkspaceInterviewRequest
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sdk.models.utils.ResultData
import kotlin.coroutines.cancellation.CancellationException

/** The workspace interview with the cloud AI, and the workspace made from it. */
interface WorkspaceInterviewApi {
    /** The next step: another question, or the workspace the AI proposes. */
    suspend fun next(answers: List<InterviewAnswer>, languages: List<String>): ResultData<WorkspaceInterviewResponse>

    /** Creates the workspace [name] with [structure] and the Tutorials folder; answers its id. */
    suspend fun create(name: String, structure: WorkspaceStructure): ResultData<String>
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
        val body = bodyOrNull<WorkspaceInterviewResponse>(response)

        if (response.status.isSuccess() && body != null && (body.question != null || body.structure != null)) {
            ResultData.Complete(body)
        } else {
            ResultData.Error(WorkspaceInterviewException(body?.error ?: "Workspace interview failed (${response.status})"))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ResultData.Error(e)
    }

    override suspend fun create(name: String, structure: WorkspaceStructure): ResultData<String> = try {
        val response = clientProvider().post("$baseUrl/${EndPoints.aiWorkspaceInterviewCreate()}") {
            contentType(ContentType.Application.Json)
            setBody(CreateWorkspaceFromInterviewRequest(name, structure))
        }
        val body = bodyOrNull<CreateWorkspaceFromInterviewResponse>(response)
        val workspaceId = body?.workspaceId

        if (response.status.isSuccess() && workspaceId != null) {
            ResultData.Complete(workspaceId)
        } else {
            ResultData.Error(WorkspaceInterviewException(body?.error ?: "The workspace was not created (${response.status})"))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ResultData.Error(e)
    }
}

/** The body as [T], or null when it isn't one; a cancellation still cancels. */
private suspend inline fun <reified T> bodyOrNull(response: HttpResponse): T? = try {
    response.body<T>()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}
