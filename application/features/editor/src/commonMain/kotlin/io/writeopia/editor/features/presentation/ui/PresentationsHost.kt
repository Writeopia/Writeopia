package io.writeopia.editor.features.presentation.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.writeopia.commonui.presentations.rememberPresentationOpener
import io.writeopia.editor.features.editor.ui.publish.PremiumOnlyDialog
import io.writeopia.editor.features.presentation.viewmodel.PresentationsController

/**
 * The dialogs of the Presentation button, shared by every platform: the dialog that makes a deck,
 * the premium notice, and the opening of a deck just made in the browser. Touch screens pass
 * [shareAsSheet], so the sharing of a deck opens in a bottom sheet.
 */
@Composable
fun PresentationsHost(controller: PresentationsController, shareAsSheet: Boolean = false) {
    val showDialog by controller.showDialog.collectAsState()
    val premiumRequested by controller.premiumRequested.collectAsState()
    val publishedPage by controller.publishedPage.collectAsState()
    val openPresentation = rememberPresentationOpener(controller::link)

    // The dialog stays, with the link of the deck.
    LaunchedEffect(publishedPage) {
        val page = publishedPage ?: return@LaunchedEffect
        controller.consumePublishedPage()
        openPresentation(page.id, page.url)
    }

    if (showDialog) {
        PresentationsDialog(
            controller = controller,
            openPresentation = openPresentation,
            onDismiss = controller::hideDialog,
            shareAsSheet = shareAsSheet,
        )
    }

    if (premiumRequested) {
        PremiumOnlyDialog(onDismiss = controller::dismissPremium)
    }
}
