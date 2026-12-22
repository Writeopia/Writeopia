package io.writeopia.crash

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics

class FirebaseCrashReporter(private val context: Context) : CrashReporter {

    private val crashlytics: FirebaseCrashlytics
        get() = FirebaseCrashlytics.getInstance()

    override var isCollectionEnabled: Boolean
        get() = crashlytics.isCrashlyticsCollectionEnabled
        set(value) {
            crashlytics.setCrashlyticsCollectionEnabled(value)
        }

    // Null without a google-services.json.
    override fun start(): Boolean = FirebaseApp.initializeApp(context) != null

    override fun discardUnsentReports(onDiscarded: () -> Unit) {
        // Crashlytics only takes the deletion as the answer for the old reports once it is waiting
        // for one, which is when this check completes. Task listeners run on the main thread.
        crashlytics.checkForUnsentReports().addOnCompleteListener {
            crashlytics.deleteUnsentReports()
            onDiscarded()
        }
    }
}
