package io.writeopia.notemenu.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.core.presentations.api.WebPresentationsApi

/**
 * Keeps the [PresentationEditor] of the edit screen of a presentation when it is a screen of its
 * own (mobile), so the edits outlive a rotation.
 */
class PresentationEditViewModel(
    api: WebPresentationsApi,
    workspaceId: suspend () -> String,
) : ViewModel() {
    val editor = PresentationEditor(viewModelScope, api, workspaceId)

    /** Opens [presentationId], unless it is already open (the screen came back after a rotation). */
    fun start(presentationId: String, title: String) {
        if (editor.state.value?.presentationId != presentationId) editor.open(presentationId, title)
    }
}
