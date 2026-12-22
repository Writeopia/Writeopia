package io.writeopia.core.presentations.jobs

import io.writeopia.ai.task.AiTaskManager
import io.writeopia.core.presentations.di.WebPresentationsInjector

/** The [PresentationJobFollower] of this platform: the in-app one unless one was [install]ed. */
object PresentationJobs {
    private var installed: PresentationJobFollower? = null

    private val inApp by lazy {
        InAppPresentationJobFollower(
            api = WebPresentationsInjector.provideApi(),
            repository = WebPresentationsInjector.provideRepository(),
            aiTaskManager = AiTaskManager.singleton(),
        )
    }

    /** Android installs its WorkManager follower when the application starts. */
    fun install(follower: PresentationJobFollower) {
        installed = follower
    }

    fun follower(): PresentationJobFollower = installed ?: inApp
}
