package io.writeopia.application

import android.app.Application
import io.writeopia.BuildConfig
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.auth.core.di.setupBearerTokenHandler
import io.writeopia.core.notifications.AiTaskNotifier
import io.writeopia.core.notifications.WorkManagerPresentationJobFollower
import io.writeopia.core.presentations.jobs.PresentationJobs
import io.writeopia.crash.CrashReporting
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import io.writeopia.persistence.room.DatabaseConfigAndroid
import io.writeopia.persistence.room.WriteopiaApplicationDatabase
import io.writeopia.persistence.room.injection.WriteopiaRoomInjector
import io.writeopia.ui.drawer.video.VideoFrameConfig

class WriteopiaApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Initialize Room database first
        val database = WriteopiaApplicationDatabase.database(DatabaseConfigAndroid.roomBuilder(this))
        WriteopiaRoomInjector.init(database)

        // Crash reports, only while a connected workspace is selected
        CrashReporting(this, database.workspaceDao()).start()

        // Initialize secure token storage (depends on Room being ready)
        AuthCoreInjectionNeo.initialize(this)

        // The connection is set up here too, not only by the activity: WorkManager may start the
        // app for a PresentationJobWorker alone, with no screen.
        WriteopiaConnectionInjector.setBaseUrl(BuildConfig.BASE_URL)
        setupBearerTokenHandler()

        VideoFrameConfig.configCoilForVideoFrame(this)

        // AI tasks run in the background, the notifications follow them for the whole process
        AiTaskNotifier(this).start()

        // Presentation jobs are followed by WorkManager, so they survive the device sleeping.
        PresentationJobs.install(WorkManagerPresentationJobFollower(this))
    }
}
