package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/**
 * The making of a presentation by the cloud AI, which runs in the background: `POST
 * .../web-presentations/generate` answers 202 with it, and `GET .../web-presentation-job/{id}`
 * tells how it goes. [status] is one of [WebPresentationJobStatus]; [presentation] is set once it is
 * `done`, [error] once it `failed`.
 */
@Serializable
data class WebPresentationJobApi(
    val id: String,
    val documentId: String,
    val status: String,
    val presentation: WebPresentationApi? = null,
    val error: String? = null,
)

/** The stages of a job, in order; [DONE] and [FAILED] are final. */
object WebPresentationJobStatus {
    const val QUEUED = "queued"
    const val PLANNING = "planning"
    const val WRITING = "writing"
    const val CHECKING = "checking"
    const val FIXING = "fixing"
    const val PUBLISHING = "publishing"
    const val DONE = "done"
    const val FAILED = "failed"

    fun isFinal(status: String) = status == DONE || status == FAILED
}
