package io.writeopia.notemenu.ui.screen.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.writeopia.aiinterview.InterviewFailed
import io.writeopia.aiinterview.ThinkingDots
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.notemenu.viewmodel.LocalPresentationsController
import io.writeopia.notemenu.viewmodel.LocalPresentationsController.Place
import io.writeopia.notemenu.viewmodel.LocalPresentationsController.Problem
import io.writeopia.resources.LocalPresentationStrings
import io.writeopia.resources.WrStrings

/**
 * What is open over the documents of the presentations made on this computer: the editor of one,
 * or how its making goes. [openInBrowser] is given its id.
 */
@Composable
fun LocalPresentationsHost(controller: LocalPresentationsController, openInBrowser: (String) -> Unit) {
    val place by controller.place.collectAsState()

    when (val current = place) {
        null -> ProblemDialog(controller)

        is Place.Editing -> Dialog(
            onDismissRequest = controller::close,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                LocalPresentationEditor(controller, current.id, openInBrowser)
            }
            // Inside the dialog: from outside it would open behind its window.
            ProblemDialog(controller)
        }

        is Place.Waiting -> Dialog(onDismissRequest = controller::close) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.background) {
                Waiting(controller, current.id, openInBrowser)
            }
            ProblemDialog(controller)
        }
    }
}

/** Closing it leaves the making going, in the AI tasks. */
@Composable
private fun Waiting(controller: LocalPresentationsController, id: String, openInBrowser: (String) -> Unit) {
    val state by controller.library.state.collectAsState()
    val menuItems by controller.library.listen(state[id]?.info?.workspaceId.orEmpty()).collectAsState(null)
    val isWorking = menuItems?.firstOrNull { it.id == id }?.local?.isWorking ?: controller.library.isWorking(id)
    val failure = state.failures[id]

    LaunchedEffect(id in state.shown) { if (id in state.shown) controller.close() }

    Column(
        modifier = Modifier.padding(28.dp).widthIn(min = 320.dp, max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(state[id]?.title.orEmpty(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        when {
            isWorking -> ThinkingDots(
                label = if (state[id]?.deck == null) {
                    LocalPresentationStrings.waitingPlanning()
                } else {
                    LocalPresentationStrings.waitingOpening()
                }
            )

            failure == null && state[id]?.deck != null -> WrButton(
                // Everything is written and no browser came: its page may have been closed.
                text = WrStrings.paOpen(),
                onClick = {
                    openInBrowser(id)
                    controller.close()
                },
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
            )

            else -> InterviewFailed(
                onRetry = { controller.resume(id) },
                message = failure ?: LocalPresentationStrings.stopped(),
                secondaryText = WrStrings.close(),
                onSecondary = controller::close,
            )
        }
    }
}

@Composable
private fun ProblemDialog(controller: LocalPresentationsController) {
    val state by controller.library.state.collectAsState()
    val place by controller.place.collectAsState()
    val problem by controller.problem.collectAsState()
    val editFailure = place?.id?.let { state.editFailures[it] }

    val message = when (problem) {
        Problem.NO_MODEL -> LocalPresentationStrings.setup()
        Problem.UNREADABLE_IMAGE -> LocalPresentationStrings.imageUnreadable()
        Problem.NOTHING_TO_PASTE -> LocalPresentationStrings.imageNone()
        Problem.OTHER -> WrStrings.waError()
        null -> editFailure ?: return
    }
    val dismiss = {
        controller.tell(null)
        place?.id?.let(controller.library::forgetEditFailure)
        Unit
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(LocalPresentationStrings.failedTitle()) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = dismiss) { Text(WrStrings.ok()) } },
    )
}
