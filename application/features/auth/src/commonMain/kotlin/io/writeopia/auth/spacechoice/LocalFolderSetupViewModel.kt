package io.writeopia.auth.spacechoice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.models.interfaces.configuration.WorkspaceConfigRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LocalFolderSetupViewModel(
    private val authRepository: AuthRepository,
    private val workspaceConfigRepository: WorkspaceConfigRepository,
) : ViewModel() {

    private val _workspaceLocalPath = MutableStateFlow("")
    val workspaceLocalPath: StateFlow<String> = _workspaceLocalPath.asStateFlow()

    /** The folder last written to the configuration: "Ready to use" waits for it. */
    private val _savedLocalPath = MutableStateFlow<String?>(null)
    val savedLocalPath: StateFlow<String?> = _savedLocalPath.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.Default) {
            val userId = authRepository.getUser().id
            val saved = workspaceConfigRepository.loadWorkspacePath(userId)
            _workspaceLocalPath.value = saved ?: ""
            _savedLocalPath.value = saved
        }
    }

    fun changeWorkspaceLocalPath(path: String) {
        // Updated right away so the text field doesn't lag behind typing; persisted below.
        _workspaceLocalPath.value = path

        viewModelScope.launch(Dispatchers.Default) {
            try {
                workspaceConfigRepository.saveWorkspacePath(path, authRepository.getUser().id)
                _savedLocalPath.value = path
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("Could not save the folder of the private space: ${e.message}")
            }
        }
    }
}
