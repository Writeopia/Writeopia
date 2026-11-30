package io.writeopia.notemenu.viewmodel

import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/**
 * The presentations Claude Code published (web pages) that the documents menu of [folderId] shows
 * as cards. They live on the backend only, so an offline or free workspace shows none. A
 * presentation whose folder is gone shows at the top level, so it can't get lost.
 *
 * Read again when the workspace changes and whenever this app publishes or unpublishes one
 * ([WebPresentationsApi.changes]).
 */
class FolderPresentations(
    private val scope: CoroutineScope,
    private val api: WebPresentationsApi,
    private val authRepository: AuthRepository,
    /** The folder shown; null where no presentation belongs (favorites, tags). */
    private val folderId: String?,
    private val folderExists: suspend (String) -> Boolean,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _presentations = MutableStateFlow<List<WebPresentation>>(emptyList())
    val presentations: StateFlow<List<WebPresentation>> = _presentations.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun start() {
        if (folderId == null) return
        scope.launch(dispatcher) {
            combine(authRepository.listenForWorkspace(), WebPresentationsApi.changes.onStart { emit(Unit) }) { workspace, _ ->
                workspace
            }.collectLatest { workspace -> load(workspace) }
        }
    }

    private suspend fun load(workspace: Workspace?) {
        val online = workspace != null && workspace.id != Workspace.disconnectedWorkspace().id
        if (!online || authRepository.getUser().tier != Tier.PREMIUM) {
            _presentations.value = emptyList()
            return
        }
        // Quiet on failure: the documents are what the menu is about.
        val all = (api.workspacePresentations(workspace.id) as? ResultData.Complete)?.data ?: return
        _presentations.value = all.filter { presentation -> belongsHere(presentation) }
    }

    private suspend fun belongsHere(presentation: WebPresentation): Boolean =
        when {
            presentation.folderId == folderId -> true
            folderId != WebPresentation.ROOT_FOLDER -> false
            // At the top level: the ones whose folder was deleted too.
            else -> !folderExists(presentation.folderId)
        }

    /** Takes the page down: its link stops working for everyone. */
    fun unpublish(presentation: WebPresentation) {
        scope.launch(dispatcher) {
            val workspaceId = authRepository.getWorkspace()?.id ?: return@launch
            when (val result = api.unpublish(workspaceId, presentation.id)) {
                is ResultData.Complete -> _presentations.value = _presentations.value.filter { it.id != presentation.id }
                is ResultData.Error -> _error.value = result.exception?.message ?: "The presentation could not be unpublished."
                else -> {}
            }
        }
    }

    fun clearError() {
        _error.value = null
    }
}
