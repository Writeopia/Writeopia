package io.writeopia.presentationassistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.PresentationInterviewRequest
import io.writeopia.app.dto.ai.PresentationInterviewResponse
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sdk.models.utils.ResultData
import kotlin.coroutines.cancellation.CancellationException

/** The presentation interview with the cloud AI. */
fun interface PresentationInterviewApi {
    /** The next step: another question, or the brief of the presentation. */
    suspend fun next(answers: List<InterviewAnswer>, languages: List<String>): ResultData<PresentationInterviewResponse>
}

/** The backend's reason (a free account, the quota), shown to the person. */
class PresentationInterviewException(message: String) : Exception(message)

/** The backend's AI service: `POST /api/ai/presentation-interview/next`. */
class KtorPresentationInterviewApi(
    private val clientProvider: () -> HttpClient,
    private val baseUrl: String,
) : PresentationInterviewApi {

    override suspend fun next(
        answers: List<InterviewAnswer>,
        languages: List<String>
    ): ResultData<PresentationInterviewResponse> = try {
        val response = clientProvider().post("$baseUrl/${EndPoints.aiPresentationInterview()}") {
            contentType(ContentType.Application.Json)
            setBody(PresentationInterviewRequest(answers, languages))
        }
        val body = bodyOrNull(response)

        if (response.status.isSuccess() && body != null && (body.question != null || body.brief != null)) {
            ResultData.Complete(body)
        } else {
            ResultData.Error(PresentationInterviewException(body?.error ?: "Presentation interview failed (${response.status})"))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ResultData.Error(e)
    }

    private suspend fun bodyOrNull(response: HttpResponse): PresentationInterviewResponse? = try {
        response.body<PresentationInterviewResponse>()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
