package io.writeopia.commonui.sharing

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.launch

/**
 * Who can open an item: its workspace or anyone with the link, and people outside the workspace,
 * by email. The same dialog as the webapp and the native iOS and Mac app. For the desktop; touch
 * screens use [ShareSheet].
 */
@Composable
fun ShareDialog(title: String, sharing: ItemSharing, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            ShareContent(title, sharing, onDismiss, Modifier.padding(24.dp))
        }
    }
}

/** [ShareDialog] in a bottom sheet, for touch screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(title: String, sharing: ItemSharing, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        ShareContent(
            title = title,
            sharing = sharing,
            // "Done" slides the sheet away before it goes.
            onDismiss = {
                coroutineScope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
            },
            modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding(),
        )
    }
}

@Composable
private fun ShareContent(title: String, sharing: ItemSharing, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    var access by remember(sharing) { mutableStateOf<ItemAccess?>(null) }
    var isWorking by remember(sharing) { mutableStateOf(false) }
    var error by remember(sharing) { mutableStateOf<String?>(null) }
    var email by remember(sharing) { mutableStateOf("") }

    // One request at a time, so an older answer can't be shown over a newer one.
    suspend fun run(request: suspend ItemSharing.() -> ResultData<ItemAccess>): Boolean {
        if (isWorking) return false
        isWorking = true
        error = null
        try {
            val result = sharing.request()
            if (result is ResultData.Complete) {
                access = result.data
                return true
            }
            error = (result as? ResultData.Error)?.exception?.message ?: "Something went wrong. Please try again."
            return false
        } finally {
            isWorking = false
        }
    }

    fun invite() {
        val address = email.trim()
        if (address.isEmpty()) return
        coroutineScope.launch {
            // Another address may have been written meanwhile.
            if (run { share(address) } && email.trim() == address) email = ""
        }
    }

    fun changeVisibility(isPublic: Boolean) {
        coroutineScope.launch {
            run {
                setPublic(isPublic).also { result ->
                    // It may have changed even so: "Try again" reads it, instead of showing the old one.
                    if (result !is ResultData.Complete) access = null
                }
            }
        }
    }

    LaunchedEffect(sharing) { run { access() } }

    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        Text(
            text = "Share \"$title\"",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(16.dp))

        access?.let { current ->
            SectionTitle("Who can open it")
            VisibilityOption(
                text = "Workspace",
                hint = "The members of the workspace, and the people you invite.",
                selected = !current.isPublic,
                enabled = !isWorking,
                onSelect = { changeVisibility(false) },
            )
            VisibilityOption(
                text = "Anyone with the link",
                hint = "No account needed.",
                selected = current.isPublic,
                enabled = !isWorking,
                onSelect = { changeVisibility(true) },
            )
            Spacer(modifier = Modifier.height(16.dp))

            SectionTitle("People outside the workspace")
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    placeholder = { Text("name@example.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { invite() }),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = ::invite, enabled = !isWorking && email.isNotBlank()) { Text("Invite") }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Hint("They get an email, and open it with a free account of that address.")

            Column(modifier = Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                current.people.forEach { person ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = person.email,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Hint("Can view")
                        TextButton(
                            onClick = { coroutineScope.launch { run { remove(person.id) } } },
                            enabled = !isWorking,
                        ) { Text("Remove") }
                    }
                }
            }
        }

        error?.let { message ->
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (isWorking) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.weight(1f))
            val link = access?.link
            if (link != null) {
                TextButton(onClick = { clipboard.setText(AnnotatedString(link)) }) { Text("Copy link") }
            } else if (!isWorking) {
                TextButton(onClick = { coroutineScope.launch { run { access() } } }) { Text("Try again") }
            }
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun VisibilityOption(text: String, hint: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled && !selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Hint(hint)
        }
    }
}
