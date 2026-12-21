package io.writeopia.core.presentations.jobs

import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.core.presentations.WebPresentationsRepository
import io.writeopia.core.presentations.api.WebPresentationException
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.response.WebPresentationJobApi
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.transformWhile

/**
 * Follows the job in the app, as a task of [aiTaskManager] (the AI tasks indicator of the
 * desktop): it goes on after the screen that started it closes, as long as the app runs.
 */
class InAppPresentationJobFollower(
    private val api: WebPresentationsApi,
    private val repository: WebPresentationsRepository,
    private val aiTaskManager: AiTaskManager,
) : PresentationJobFollower {

    /** The jobs followed in this run of the app (a handful), so following again only listens. */
    private val updates = mutableMapOf<String, MutableStateFlow<PresentationJobUpdate>>()

    override fun follow(workspaceId: String, jobId: String, description: String): Flow<PresentationJobUpdate> {
        val taskId = taskId(jobId)
        val state = updates[jobId] ?: MutableStateFlow<PresentationJobUpdate>(
            PresentationJobUpdate.Working(WebPresentationJobStatus.QUEUED)
        ).also { state ->
            updates[jobId] = state
            enqueue(workspaceId, jobId, description, taskId, state)
        }

        // A task cancelled from the indicator ends without an update of its own.
        return combine(state, aiTaskManager.tasks) { update, tasks ->
            val task = tasks.firstOrNull { it.id == taskId }
            val cancelled = task == null || task.status == AiTaskStatus.CANCELLED
            if (update is PresentationJobUpdate.Working && cancelled) PresentationJobUpdate.Failed(null) else update
        }.transformWhile { update ->
            emit(update)
            update is PresentationJobUpdate.Working
        }
    }

    override fun cancel(jobId: String) {
        aiTaskManager.cancelTask(taskId(jobId))
    }

    private fun enqueue(
        workspaceId: String,
        jobId: String,
        description: String,
        taskId: String,
        state: MutableStateFlow<PresentationJobUpdate>,
    ) {
        aiTaskManager.enqueueTask(
            id = taskId,
            type = AiTaskType.PRESENTATION,
            description = description,
            // The backend makes it: no reason to hold up the other AI tasks for minutes.
            exclusive = false,
        ) {
            // Followed from its id: the first read tells where it is.
            val started = WebPresentationJobApi(id = jobId, documentId = "", status = WebPresentationJobStatus.QUEUED)
            val result = api.follow(workspaceId, started) { stage ->
                aiTaskManager.updateTaskDescription(taskId, "$description: ${WebPresentationsApi.stageText(stage)}")
                state.value = PresentationJobUpdate.Working(stage)
            }
            when (result) {
                is ResultData.Complete -> {
                    repository.keep(result.data, workspaceId)
                    state.value = PresentationJobUpdate.Done(result.data)
                    Result.success(Unit)
                }

                is ResultData.Error -> fail(state, result.exception?.message)
                else -> fail(state, null)
            }
        }
    }

    private fun fail(state: MutableStateFlow<PresentationJobUpdate>, message: String?): Result<Unit> {
        val reason = message?.takeIf { it.isNotBlank() } ?: GENERIC_ERROR
        state.value = PresentationJobUpdate.Failed(reason)
        return Result.failure(WebPresentationException(reason))
    }

    private fun taskId(jobId: String) = "presentation-job-$jobId"

    private companion object {
        const val GENERIC_ERROR = "Something went wrong. Please try again."
    }
}
