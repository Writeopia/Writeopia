package io.writeopia.localpresentations

import io.writeopia.ai.structured.StructuredAi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.prefs.Preferences

/** Gives this app its local presentations. Only the desktop app calls it, once. */
object LocalPresentationsInstaller {

    /** [folder] keeps the presentations; [ai] is the local model picked in the settings now. */
    fun install(folder: File, ai: suspend () -> StructuredAi?) {
        if (LocalPresentationsConnection.presentations != null) return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val presentations = LocalPresentations(
            store = FilePresentationStore(folder),
            viewer = SlidesServer(),
            catalog = SlidesFramework.catalog(),
            localAi = ai,
            preferredLanguages = { listOf(Locale.getDefault().toLanguageTag()) },
            scope = scope,
        )
        LocalPresentationsConnection.presentations = presentations
        LocalPresentationsConnection.choice = PreferredAi(Preferences.userRoot().node("io/writeopia/presentations"))
        scope.launch { presentations.load() }
    }

    private class PreferredAi(private val preferences: Preferences) : LocalPresentationsConnection.AiChoice {
        override var ai: String?
            get() = preferences.get(KEY, null)
            set(value) = if (value == null) preferences.remove(KEY) else preferences.put(KEY, value)
    }

    private const val KEY = "ai"
}
