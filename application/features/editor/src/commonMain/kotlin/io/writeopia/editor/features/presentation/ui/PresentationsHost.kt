package io.writeopia.editor.features.presentation.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import io.writeopia.editor.features.editor.ui.publish.PremiumOnlyDialog
import io.writeopia.editor.features.presentation.viewmodel.PresentationsController

/**
 * The dialogs of the Presentation button, shared by every platform: the dialog that makes a deck,
 * the premium notice, and the opening of a deck just published in the browser.
 */
@Composable
fun PresentationsHost(controller: PresentationsController) {
    val showDialog by controller.showDialog.collectAsState()
    val premiumRequested by controller.premiumRequested.collectAsState()
    val publishedPage by controller.publishedPage.collectAsState()
    val uriHandler = LocalUriHandler.current

    // The dialog stays, with the link of the deck.
    LaunchedEffect(publishedPage) {
        val page = publishedPage ?: return@LaunchedEffect
        controller.consumePublishedPage()
        runCatching { uriHandler.openUri(page.url) }
    }

    if (showDialog) {
        PresentationsDialog(controller = controller, onDismiss = controller::hideDialog)
    }

    if (premiumRequested) {
        PremiumOnlyDialog(onDismiss = controller::dismissPremium)
    }
}
