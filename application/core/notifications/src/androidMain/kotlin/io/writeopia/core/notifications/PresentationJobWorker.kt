package io.writeopia.core.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationException
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.core.presentations.di.WebPresentationsInjector
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Follows a presentation job of the cloud AI until its page is published, apart from the screen
 * that started it (Android's [io.writeopia.core.presentations.jobs.PresentationJobFollower]). A
 * background worker, no foreground service: when the device sleeps WorkManager stops it and runs
 * it again later (the network is a constraint); each run reads the job where it is, since the
 * backend keeps making it meanwhile and keeps the job a day. Once published, the card is kept in
 * the local database, so the documents menu shows it, and the notification says so.
 */
class PresentationJobWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val workspaceId = inputData.getString(KEY_WORKSPACE_ID) ?: return Result.failure()
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()

        val api = WebPresentationsInjector.provideApi()
        val notifications = PresentationJobNotifications(applicationContext)
        var lastStage: String? = null
        var misses = 0

        while (true) {
            val job = try {
                api.readJob(workspaceId, jobId)
            } catch (e: WebPresentationException) {
                return failed(notifications, jobId, e.message)
            }

            if (job == null) {
                // Offline: WorkManager runs it again once there is a connection.
                if (++misses >= MAX_MISSES) {
                    notifications.working(jobId, applicationContext.getString(R.string.presentation_job_waiting))
                    return Result.retry()
                }
            } else {
                misses = 0
                when (job.status) {
                    WebPresentationJobStatus.DONE -> {
                        val presentation = WebPresentationsApi.presentationOf(job)
                            ?: return failed(notifications, jobId, null)
                        // The result is told whatever happens to the local card (a sync brings it too).
                        try {
                            WebPresentationsInjector.provideRepository().keep(presentation, workspaceId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                        WebPresentationsApi.changes.tryEmit(Unit)
                        notifications.done(jobId, presentation)
                        return Result.success(presentation.toData())
                    }

                    WebPresentationJobStatus.FAILED -> return failed(notifications, jobId, job.error)

                    else -> if (job.status != lastStage) {
                        lastStage = job.status
                        setProgress(workDataOf(KEY_STAGE to job.status))
                        notifications.working(jobId, WebPresentationsApi.stageText(job.status))
                    }
                }
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private fun failed(notifications: PresentationJobNotifications, jobId: String, message: String?): Result {
        val reason = message?.takeIf { it.isNotBlank() } ?: GENERIC_ERROR
        notifications.failed(jobId, reason)
        return Result.failure(workDataOf(KEY_ERROR to reason))
    }

    companion object {
        const val KEY_WORKSPACE_ID = "workspaceId"
        const val KEY_JOB_ID = "jobId"
        const val KEY_STAGE = "stage"
        const val KEY_ERROR = "error"

        private const val KEY_ID = "id"
        private const val KEY_TITLE = "title"
        private const val KEY_URL = "url"

        /** WorkManager refuses output over 10 KB: the title is cut well below that. */
        private const val MAX_TITLE_IN_OUTPUT = 300

        private const val POLL_INTERVAL_MS = 2_000L
        private const val MAX_MISSES = 3
        private const val GENERIC_ERROR = "Something went wrong. Please try again."

        /**
         * What the screen needs of the page (its id, title and link), bounded: the rest (folder,
         * favorite) is in the local card.
         */
        private fun WebPresentation.toData(): Data = workDataOf(
            KEY_ID to id,
            KEY_TITLE to title.take(MAX_TITLE_IN_OUTPUT),
            KEY_URL to url,
        )

        /** The presentation a finished worker answered. */
        internal fun presentationOf(data: Data): WebPresentation? {
            val id = data.getString(KEY_ID) ?: return null
            return WebPresentation(
                id = id,
                documentId = "",
                title = data.getString(KEY_TITLE).orEmpty(),
                url = data.getString(KEY_URL).orEmpty(),
                updatedAt = 0,
                folderId = WebPresentation.ROOT_FOLDER,
                favorite = false,
                createdAt = 0,
            )
        }
    }
}
