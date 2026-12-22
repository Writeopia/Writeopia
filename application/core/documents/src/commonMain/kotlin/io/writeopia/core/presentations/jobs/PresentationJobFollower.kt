package io.writeopia.core.presentations.jobs

import io.writeopia.core.presentations.api.WebPresentation
import kotlinx.coroutines.flow.Flow

/** How a presentation job the cloud AI is making goes, as the screen that started it sees it. */
sealed interface PresentationJobUpdate {
    /** Still being made; [stage] is the job's status (`WebPresentationsApi.stageText`). */
    data class Working(val stage: String) : PresentationJobUpdate

    data class Done(val presentation: WebPresentation) : PresentationJobUpdate

    /** It could not be made, or the following was cancelled; [message] says why when known. */
    data class Failed(val message: String?) : PresentationJobUpdate
}

/**
 * Follows a presentation job once the backend took it (`WebPresentationsApi.startGeneration` /
 * `startFromBrief`), apart from the screen that started it: the screen may close ("Do in
 * background") and the job is still followed, its card kept in the local database once published.
 *
 * Android follows with WorkManager (`PresentationJobWorker`), so it survives the device sleeping
 * and the process being stopped; the other platforms follow in the app, as an AI task
 * ([InAppPresentationJobFollower]).
 */
interface PresentationJobFollower {
    /**
     * Starts following [jobId] (once: following the same job again only listens) and answers
     * its updates, ending with [PresentationJobUpdate.Done] or [PresentationJobUpdate.Failed].
     * Collecting is only listening: stopping the collection doesn't stop the following.
     * [description] names it in the notification or the AI tasks list.
     */
    fun follow(workspaceId: String, jobId: String, description: String): Flow<PresentationJobUpdate>

    /**
     * Stops [jobId]: it is no longer followed, and the backend is asked to stop making it
     * (`WebPresentationsApi.cancelJob`). A job the backend was already publishing still ends
     * published: its card shows at the next sync.
     */
    fun cancel(workspaceId: String, jobId: String)
}
