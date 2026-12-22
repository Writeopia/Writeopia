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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * Follows the job in the app, as a task of [aiTaskManager] (the AI tasks indicator of the
 * desktop): it goes on after the screen that started it closes, as long as the app runs.
 */
class InAppPresentationJobFollower(
    private val api: WebPresentationsApi,
    private val repository: WebPresentationsRepository,
    private val aiTaskManager: AiTaskManager,
    /** Where the backend is asked to stop a job: outlives the screen that cancelled it. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : PresentationJobFollower {

    /**
     * The jobs followed in this run of the app (a handful), so following again only listens.
     * Swapped atomically: the editor and the assistant may follow at the same moment, and a job
     * is enqueued only by the call whose state went in.
     */
    private val followed = MutableStateFlow<Map<String, Following>>(emptyMap())

    /** One following of a job: its own task (a job followed again gets a new one). */
    private class Following(val taskId: String, val attempt: Int) {
        val state = MutableStateFlow<PresentationJobUpdate>(PresentationJobUpdate.Working(WebPresentationJobStatus.QUEUED))
    }

    /** The jobs the backend was asked to stop, so it is asked once. */
    private val stopped = MutableStateFlow<Set<String>>(emptySet())

    override fun follow(workspaceId: String, jobId: String, description: String): Flow<PresentationJobUpdate> {
        var fresh: Following? = null
        val after = followed.updateAndGet { all ->
            val known = all[jobId]
            if (known != null && !isOver(known)) {
                all
            } else {
                // A job whose following failed or was stopped is followed again: the backend may
                // still be making it (the same job, never a new one).
                val attempt = (known?.attempt ?: 0) + 1
                val following = Following(taskId(jobId, attempt), attempt)
                fresh = following
                all + (jobId to following)
            }
        }
        val following = after.getValue(jobId)
        val taskId = following.taskId
        val state = following.state
        if (following === fresh) enqueue(workspaceId, jobId, description, taskId, state)

        // A cancel is written in the state ([cancel], or the task's cancellation); this also
        // covers a task cancelled before it ran. A task gone from the list is not a cancel: a
        // finished one is removed too, and its removal can be seen before its Done.
        return combine(state, aiTaskManager.tasks) { update, tasks ->
            val cancelled = tasks.firstOrNull { it.id == taskId }?.status == AiTaskStatus.CANCELLED
            if (update is PresentationJobUpdate.Working && cancelled) PresentationJobUpdate.Failed(null) else update
        }.transformWhile { update ->
            emit(update)
            update is PresentationJobUpdate.Working
        }
    }

    /** True when nothing follows the job anymore: its following failed, or its task was stopped. */
    private fun isOver(following: Following): Boolean = when (following.state.value) {
        is PresentationJobUpdate.Done -> false
        is PresentationJobUpdate.Failed -> true
        is PresentationJobUpdate.Working -> {
            val task = aiTaskManager.tasks.value.firstOrNull { it.id == following.taskId }
            task == null || task.status == AiTaskStatus.CANCELLED || task.status == AiTaskStatus.FAILED
        }
    }

    override fun cancel(workspaceId: String, jobId: String) {
        followed.value[jobId]?.let { following ->
            following.state.stop()
            aiTaskManager.cancelTask(following.taskId)
        }
        stopOnBackend(workspaceId, jobId)
    }

    /** Ends a following still working as cancelled (a [PresentationJobUpdate.Failed] with no message). */
    private fun MutableStateFlow<PresentationJobUpdate>.stop() {
        update { if (it is PresentationJobUpdate.Working) PresentationJobUpdate.Failed(null) else it }
    }

    private fun stopOnBackend(workspaceId: String, jobId: String) {
        val first = stopped.getAndUpdate { it + jobId }.contains(jobId).not()
        if (first) scope.launch { api.cancelJob(workspaceId, jobId) }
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
            val result = try {
                api.follow(workspaceId, started) { stage ->
                    aiTaskManager.updateTaskDescription(taskId, "$description: ${WebPresentationsApi.stageText(stage)}")
                    // Never over an end: a stage read just before a cancel comes after it.
                    state.update { if (it is PresentationJobUpdate.Working) PresentationJobUpdate.Working(stage) else it }
                }
            } catch (e: CancellationException) {
                state.stop()
                // Stopped from the AI tasks indicator: the backend stops making it too. A cancelled
                // task may have left the list already; one still running was cut by the app closing.
                val task = aiTaskManager.tasks.value.firstOrNull { it.id == taskId }
                if (task == null || task.status == AiTaskStatus.CANCELLED) {
                    stopOnBackend(workspaceId, jobId)
                }
                throw e
            }
            when (result) {
                is ResultData.Complete -> {
                    // Published: the screen learns it whatever happens to the local card, which a
                    // later sync also brings.
                    state.value = PresentationJobUpdate.Done(result.data)
                    try {
                        repository.keep(result.data, workspaceId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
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

    private fun taskId(jobId: String, attempt: Int) =
        if (attempt == 1) "presentation-job-$jobId" else "presentation-job-$jobId-$attempt"

    private companion object {
        const val GENERIC_ERROR = "Something went wrong. Please try again."
    }
}
