package io.writeopia.commonui.presentations

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.launch

/**
 * Opens a presentation in the browser, given its id and its public link (empty while it is
 * private). [link] answers the address to open: for a private one, a temporary link the backend
 * gives to the members of the workspace. Says why when it can't be opened (offline).
 */
@Composable
fun rememberPresentationOpener(
    link: suspend (id: String, publicUrl: String) -> ResultData<String>,
): (id: String, publicUrl: String) -> Unit {
    val currentLink by rememberUpdatedState(link)
    val openLink = rememberLinkOpener()

    return remember(openLink) {
        { id, publicUrl -> openLink { currentLink(id, publicUrl) } }
    }
}

/** Opens in the browser the link of a presentation that the function given answers. */
@Composable
fun rememberLinkOpener(): (link: suspend () -> ResultData<String>) -> Unit {
    val uriHandler = LocalUriHandler.current
    val coroutineScope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("Could not open the presentation") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } }
        )
    }

    return remember(uriHandler, coroutineScope) {
        { link ->
            coroutineScope.launch {
                when (val result = link()) {
                    // Without the reason, which may have the temporary link in it.
                    is ResultData.Complete -> runCatching { uriHandler.openUri(result.data) }
                        .onFailure { error = "The browser could not be opened." }
                    is ResultData.Error -> error = result.exception?.message ?: "Writeopia could not reach its server."
                    else -> Unit
                }
            }
        }
    }
}
