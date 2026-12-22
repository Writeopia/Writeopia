package io.writeopia.core.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.writeopia.core.presentations.di.WebPresentationsInjector
import io.writeopia.core.presentations.jobs.PresentationJobFollower
import io.writeopia.core.presentations.jobs.PresentationJobUpdate
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.transformWhile
import java.util.concurrent.TimeUnit

/**
 * Android's [PresentationJobFollower]: each job is followed by a [PresentationJobWorker], unique
 * per job, so the following outlives the screen, the device sleeping and the process. The screen
 * only listens to the worker's state; the worker writes the notification.
 */
class WorkManagerPresentationJobFollower(context: Context) : PresentationJobFollower {

    private val appContext = context.applicationContext
    private val workManager get() = WorkManager.getInstance(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun follow(workspaceId: String, jobId: String, description: String): Flow<PresentationJobUpdate> {
        val request = OneTimeWorkRequestBuilder<PresentationJobWorker>()
            .setInputData(
                workDataOf(
                    PresentationJobWorker.KEY_WORKSPACE_ID to workspaceId,
                    PresentationJobWorker.KEY_JOB_ID to jobId,
                )
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        // Following the same job again (a screen opened again) only listens.
        workManager.enqueueUniqueWork(workName(jobId), ExistingWorkPolicy.KEEP, request)
        _followed.value = true

        return workManager.getWorkInfosForUniqueWorkFlow(workName(jobId))
            .mapNotNull { infos -> infos.firstOrNull() }
            .map(::update)
            .transformWhile { update ->
                emit(update)
                update is PresentationJobUpdate.Working
            }
    }

    override fun cancel(workspaceId: String, jobId: String) {
        workManager.cancelUniqueWork(workName(jobId))
        PresentationJobNotifications(appContext).cancel(jobId)
        // The backend stops making it too (a worker stopped by the system, asleep, doesn't).
        scope.launch { WebPresentationsInjector.provideApi().cancelJob(workspaceId, jobId) }
    }

    private fun update(info: WorkInfo): PresentationJobUpdate =
        when (info.state) {
            WorkInfo.State.SUCCEEDED -> PresentationJobWorker.presentationOf(info.outputData)
                ?.let { PresentationJobUpdate.Done(it) }
                ?: PresentationJobUpdate.Failed(null)

            WorkInfo.State.FAILED -> PresentationJobUpdate.Failed(info.outputData.getString(PresentationJobWorker.KEY_ERROR))
            WorkInfo.State.CANCELLED -> PresentationJobUpdate.Failed(null)
            else -> PresentationJobUpdate.Working(
                info.progress.getString(PresentationJobWorker.KEY_STAGE) ?: WebPresentationJobStatus.QUEUED
            )
        }

    companion object {
        private const val TAG = "presentation-job"
        private const val BACKOFF_SECONDS = 30L

        private val _followed = MutableStateFlow(false)

        /** True once a presentation job was handed to WorkManager: its notification is coming. */
        val followed: StateFlow<Boolean> = _followed.asStateFlow()

        private fun workName(jobId: String) = "presentation-job-$jobId"
    }
}
