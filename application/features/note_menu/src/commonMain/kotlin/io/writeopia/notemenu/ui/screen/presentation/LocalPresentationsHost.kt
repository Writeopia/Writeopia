package io.writeopia.notemenu.ui.screen.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.writeopia.localpresentations.LocalPresentationActivity
import io.writeopia.localpresentations.LocalPresentations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the documents menu does with the presentations made on this computer; null where there are
 * none. The cards read it for the actions only these presentations have.
 */
val LocalPresentationsMenu = staticCompositionLocalOf<LocalPresentationsMenuState?> { null }

@Stable
class LocalPresentationsMenuState(
    internal val library: LocalPresentations,
    private val scope: CoroutineScope,
) {
    internal var editing by mutableStateOf<String?>(null)
    internal var waiting by mutableStateOf<String?>(null)
    internal var message by mutableStateOf<String?>(null)

    /**
     * Shows how it goes while there is nothing to open yet. False for a presentation that has
     * slides, or that isn't of this computer: it opens in the browser.
     */
    fun showProgress(id: String): Boolean {
        val presentation = library[id] ?: return false
        if (presentation.deck != null) return false
        waiting = id
        return true
    }

    /** False when it isn't a presentation of this computer. */
    fun edit(id: String): Boolean {
        if (library[id] == null) return false
        if (!showProgress(id)) editing = id
        return true
    }

    /** Writes what is missing; the browser opens on it. */
    fun resume(id: String) {
        library.resume(id)
        showProgress(id)
    }

    fun export(id: String, folder: String) {
        scope.launch {
            message = library.export(id, folder).fold(
                onSuccess = { path -> "Saved as $path" },
                onFailure = { error -> "The presentation could not be saved. ${error.message.orEmpty()}".trim() },
            )
        }
    }
}

/** The dialogs of [menu]: the edit screen, how a new presentation goes, and what was exported. */
@Composable
fun LocalPresentationsHost(menu: LocalPresentationsMenuState) {
    menu.editing?.let { id ->
        Dialog(onDismissRequest = { menu.editing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                LocalPresentationEditScreen(menu.library, id, onClose = { menu.editing = null })
            }
        }
    }

    menu.waiting?.let { id -> WaitingDialog(menu, id) }

    menu.message?.let { message ->
        AlertDialog(
            onDismissRequest = { menu.message = null },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { menu.message = null }) { Text("OK") } },
        )
    }
}

/** Until the presentation has slides (the browser then opens by itself), or why it has none. */
@Composable
private fun WaitingDialog(menu: LocalPresentationsMenuState, id: String) {
    val presentations by menu.library.presentations.collectAsState()
    val activity by remember(id) { menu.library.activity(id) }.collectAsState(LocalPresentationActivity(isWorking = true))
    val presentation = presentations.firstOrNull { it.id == id }
    val isOver = presentation == null || presentation.deck != null

    LaunchedEffect(isOver) { if (isOver) menu.waiting = null }
    if (presentation == null) return

    AlertDialog(
        onDismissRequest = { menu.waiting = null },
        modifier = Modifier.testTag("localPresentation.waiting"),
        title = { Text(presentation.title) },
        text = {
            if (activity.isWorking) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Planning the presentation. It opens in the browser once it has slides.")
                }
            } else {
                Text(activity.failure ?: "The presentation has no slides yet.")
            }
        },
        confirmButton = {
            if (!activity.isWorking) {
                TextButton(onClick = { menu.library.resume(id) }) { Text(if (activity.failure == null) "Continue" else "Try again") }
            }
        },
        dismissButton = { TextButton(onClick = { menu.waiting = null }) { Text("Close") } },
    )
}
