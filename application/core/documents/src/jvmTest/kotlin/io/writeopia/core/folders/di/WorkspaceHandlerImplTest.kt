package io.writeopia.core.folders.di

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.writeopia.app.dto.PaginatedUserSearchResponse
import io.writeopia.app.dto.SearchUserApi
import io.writeopia.auth.core.data.WorkspaceApi
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.folders.sync.ConfigFileWatcher
import io.writeopia.core.folders.sync.WorkspaceSync
import io.writeopia.models.interfaces.configuration.WorkspaceConfigRepository
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class WorkspaceHandlerImplTest {

    private var testScope: CoroutineScope? = null

    @AfterTest
    fun tearDown() {
        testScope?.cancel()
    }

    @Test
    fun `startAutoSync should start watching when path is not blank`() = runBlocking {
        val fakeWatcher = FakeConfigFileWatcher()
        val handler = createHandler(configFileWatcher = fakeWatcher, savedPath = "/some/path")
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        // Set a path first
        handler.changeWorkspaceLocalPath("/some/path")
        delay(100) // Wait for coroutine

        handler.startAutoSync()

        assertTrue(fakeWatcher.isWatching)
        assertTrue(handler.isAutoSyncEnabled.value)
    }

    @Test
    fun `startAutoSync should not start watching when path is blank`() = runBlocking {
        val fakeWatcher = FakeConfigFileWatcher()
        val handler = createHandler(configFileWatcher = fakeWatcher, savedPath = null)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        handler.startAutoSync()

        assertFalse(fakeWatcher.isWatching)
        assertFalse(handler.isAutoSyncEnabled.value)
    }

    @Test
    fun `stopAutoSync should stop watching`() = runBlocking {
        val fakeWatcher = FakeConfigFileWatcher()
        val handler = createHandler(configFileWatcher = fakeWatcher, savedPath = "/some/path")
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        handler.changeWorkspaceLocalPath("/some/path")
        delay(100)

        handler.startAutoSync()
        assertTrue(fakeWatcher.isWatching)

        handler.stopAutoSync()

        assertFalse(fakeWatcher.isWatching)
        assertFalse(handler.isAutoSyncEnabled.value)
    }

    @Test
    fun `localSyncRequired should emit when configChanges emits non-null`() = runBlocking {
        val fakeWatcher = FakeConfigFileWatcher()
        val handler = createHandler(configFileWatcher = fakeWatcher)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        var emissionCount = 0
        val job = scope.launch {
            handler.localSyncRequired.collect {
                emissionCount++
            }
        }

        // Give time for collector to start
        delay(50)

        // Emit a config change
        fakeWatcher.emitChange(1000L)
        delay(50)

        assertEquals(1, emissionCount)

        // Emit another change
        fakeWatcher.emitChange(2000L)
        delay(50)

        assertEquals(2, emissionCount)

        job.cancel()
    }

    @Test
    fun `localSyncRequired should not emit when configChanges emits null`() = runBlocking {
        val fakeWatcher = FakeConfigFileWatcher()
        val handler = createHandler(configFileWatcher = fakeWatcher)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        var emissionCount = 0
        val job = scope.launch {
            handler.localSyncRequired.collect {
                emissionCount++
            }
        }

        // Give time for collector to start
        delay(50)

        // Emit null (should not trigger localSyncRequired)
        fakeWatcher.emitChange(null)
        delay(50)

        assertEquals(0, emissionCount)

        job.cancel()
    }

    @Test
    fun `changeWorkspaceLocalPath should restart watcher if auto-sync was enabled`() = runBlocking {
        val fakeWatcher = FakeConfigFileWatcher()
        var savedPath = "/path/one"
        val mockConfigRepo = mockk<WorkspaceConfigRepository> {
            coEvery { saveWorkspacePath(any(), any()) } answers {
                savedPath = firstArg()
            }
            coEvery { loadWorkspacePath(any()) } answers { savedPath }
        }
        val handler = createHandler(
            configFileWatcher = fakeWatcher,
            workspaceConfigRepository = mockConfigRepo
        )
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        // Start auto-sync with initial path
        handler.changeWorkspaceLocalPath("/path/one")
        delay(100)
        handler.startAutoSync()
        assertTrue(fakeWatcher.isWatching)
        assertEquals("/path/one", fakeWatcher.lastWatchedPath)

        // Change path - should restart watcher
        handler.changeWorkspaceLocalPath("/path/two")
        delay(100)

        assertTrue(fakeWatcher.isWatching)
        assertEquals("/path/two", fakeWatcher.lastWatchedPath)
    }

    @Test
    fun `changeWorkspaceLocalPath should not start watcher if auto-sync was not enabled`() = runBlocking {
        val fakeWatcher = FakeConfigFileWatcher()
        val handler = createHandler(configFileWatcher = fakeWatcher, savedPath = "/path/one")
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        // Change path without enabling auto-sync
        handler.changeWorkspaceLocalPath("/path/one")
        delay(100)

        assertFalse(fakeWatcher.isWatching)
    }

    @Test
    fun `loadAvailableWorkspaces does not call the backend in the private space`() = runBlocking {
        val workspaceApi = mockk<WorkspaceApi>()
        val handler = createHandler(isLoggedIn = false, workspaceApi = workspaceApi)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        handler.loadAvailableWorkspaces()
        val result = handler.availableWorkspaces.first { it is ResultData.Complete }

        assertEquals(ResultData.Complete(emptyList()), result)
        coVerify(exactly = 0) { workspaceApi.getAvailableWorkspaces() }
    }

    @Test
    fun `loadAvailableWorkspaces asks the backend when logged in`() = runBlocking {
        val workspaces = listOf(Workspace.disconnectedWorkspace().copy(id = "cloud", name = "Cloud"))
        val workspaceApi = mockk<WorkspaceApi> {
            coEvery { getAvailableWorkspaces() } returns ResultData.Complete(workspaces)
        }
        val handler = createHandler(isLoggedIn = true, workspaceApi = workspaceApi)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        handler.loadAvailableWorkspaces()
        val result = handler.availableWorkspaces.first { it is ResultData.Complete }

        assertEquals(ResultData.Complete(workspaces), result)
    }

    @Test
    fun `the first workspace is selected until the user picks another one`() = runBlocking {
        val first = Workspace.disconnectedWorkspace().copy(id = "ws1", name = "First")
        val second = Workspace.disconnectedWorkspace().copy(id = "ws2", name = "Second")
        val workspaceApi = mockk<WorkspaceApi> {
            coEvery { getAvailableWorkspaces() } returns ResultData.Complete(listOf(first, second))
        }
        val handler = createHandler(isLoggedIn = true, workspaceApi = workspaceApi)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        // Nothing is selected while the workspaces are not loaded yet.
        assertEquals(null, handler.selectedWorkspace.first())

        handler.loadAvailableWorkspaces()
        handler.availableWorkspaces.first { it is ResultData.Complete }

        assertEquals(first, handler.selectedWorkspace.first())

        handler.selectWorkspaceToManage("ws2")
        assertEquals(second, handler.selectedWorkspace.first())

        // Selecting the current workspace again keeps it selected instead of clearing it.
        handler.selectWorkspaceToManage("ws2")
        assertEquals(second, handler.selectedWorkspace.first())
    }

    @Test
    fun `onUserSearchQueryChange searches users and onUserSuggestionSelect updates query without re-searching`() = runBlocking {
        val candidate = SearchUserApi(id = "u1", name = "Alice", username = "alice")
        val workspace = Workspace.disconnectedWorkspace().copy(id = "ws1", name = "Team")
        val workspaceApi = mockk<WorkspaceApi> {
            coEvery { getAvailableWorkspaces() } returns ResultData.Complete(listOf(workspace))
            coEvery {
                searchUsers(workspaceId = "ws1", usernameQuery = "ali", pageSize = 5)
            } returns ResultData.Complete(
                PaginatedUserSearchResponse(
                    users = listOf(candidate),
                    page = 1,
                    pageSize = 5,
                    hasNextPage = false,
                )
            )
        }
        val handler = createHandler(isLoggedIn = true, workspaceApi = workspaceApi)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        // The search runs in the selected workspace, which has to be among the loaded ones.
        handler.loadAvailableWorkspaces()
        handler.availableWorkspaces.first { it is ResultData.Complete }
        handler.selectWorkspaceToManage("ws1")
        handler.onUserSearchQueryChange("@ali")

        val searchResult = handler.userSearchResults.first { it is ResultData.Complete }
        assertEquals(ResultData.Complete(listOf(candidate)), searchResult)

        // Selecting a suggestion sets the username and clears results without triggering another search
        handler.onUserSuggestionSelect(candidate)
        assertEquals("alice", handler.userSearchQuery.value)
        assertTrue(handler.userSearchResults.value is ResultData.Idle)

        delay(400)
        coVerify(exactly = 1) { workspaceApi.searchUsers(any(), any(), any(), any()) }
    }

    @Test
    fun `a list reload that answers after a deletion doesn't bring the deleted workspace back`() = runBlocking {
        val kept = Workspace.disconnectedWorkspace().copy(id = "kept", name = "Kept")
        val deleted = Workspace.disconnectedWorkspace().copy(id = "deleted", name = "Deleted")
        val reloadAnswer = kotlinx.coroutines.CompletableDeferred<ResultData<List<Workspace>>>()
        val workspaceApi = mockk<WorkspaceApi> {
            coEvery { getAvailableWorkspaces() } coAnswers { reloadAnswer.await() }
            coEvery { deleteWorkspace("deleted") } returns ResultData.Complete(Unit)
        }
        val handler = createHandler(isLoggedIn = true, workspaceApi = workspaceApi)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        testScope = scope
        handler.initScope(scope)

        // The reload starts, then the deletion finishes before its answer comes.
        handler.loadAvailableWorkspaces()
        assertEquals(ResultData.Complete(Unit), handler.deleteWorkspace("deleted"))
        reloadAnswer.complete(ResultData.Complete(listOf(kept, deleted)))

        val workspaces = handler.availableWorkspaces.first { it is ResultData.Complete }
        assertEquals(ResultData.Complete(listOf(kept)), workspaces)
    }

    @Test
    fun `a deletion whose answer was lost counts as done once the workspace is gone from the list`() = runBlocking {
        val kept = Workspace.disconnectedWorkspace().copy(id = "kept", name = "Kept")
        val workspaceApi = mockk<WorkspaceApi> {
            coEvery { deleteWorkspace("deleted") } returns ResultData.Error(
                io.writeopia.auth.core.exceptions.NotWorkspaceAdminException()
            )
            coEvery { getAvailableWorkspaces() } returns ResultData.Complete(listOf(kept))
        }
        val handler = createHandler(isLoggedIn = true, workspaceApi = workspaceApi)
        handler.initScope(CoroutineScope(Dispatchers.Default + Job()).also { testScope = it })

        assertEquals(ResultData.Complete(Unit), handler.deleteWorkspace("deleted"))
    }

    @Test
    fun `a refusal for a workspace still listed stays an error`() = runBlocking {
        val stillThere = Workspace.disconnectedWorkspace().copy(id = "ws", name = "Team")
        val refusal = ResultData.Error<Unit>(io.writeopia.auth.core.exceptions.NotWorkspaceAdminException())
        val workspaceApi = mockk<WorkspaceApi> {
            coEvery { deleteWorkspace("ws") } returns refusal
            coEvery { getAvailableWorkspaces() } returns ResultData.Complete(listOf(stillThere))
        }
        val handler = createHandler(isLoggedIn = true, workspaceApi = workspaceApi)
        handler.initScope(CoroutineScope(Dispatchers.Default + Job()).also { testScope = it })

        assertEquals(refusal, handler.deleteWorkspace("ws"))
    }

    private fun createHandler(
        configFileWatcher: ConfigFileWatcher = FakeConfigFileWatcher(),
        workspaceConfigRepository: WorkspaceConfigRepository? = null,
        savedPath: String? = null,
        isLoggedIn: Boolean = false,
        workspaceApi: WorkspaceApi = mockk(),
    ): WorkspaceHandlerImpl {
        val mockAuthRepo = mockk<AuthRepository> {
            coEvery { getUser() } returns WriteopiaUser.disconnectedUser()
            coEvery { getWorkspace() } returns Workspace.disconnectedWorkspace()
            coEvery { listenForUser() } returns MutableStateFlow(WriteopiaUser.disconnectedUser())
            coEvery { listenForWorkspace() } returns MutableStateFlow(Workspace.disconnectedWorkspace())
            coEvery { isLoggedIn() } returns isLoggedIn
        }

        val mockWorkspaceApi = workspaceApi
        val mockWorkspaceSync = mockk<WorkspaceSync>()

        val mockConfigRepo = workspaceConfigRepository ?: mockk<WorkspaceConfigRepository> {
            coEvery { saveWorkspacePath(any(), any()) } returns Unit
            coEvery { loadWorkspacePath(any()) } returns savedPath
        }

        return WorkspaceHandlerImpl(
            authRepository = mockAuthRepo,
            workspaceApi = mockWorkspaceApi,
            workspaceSync = mockWorkspaceSync,
            workspaceConfigRepository = mockConfigRepo,
            configFileWatcher = configFileWatcher
        )
    }
}

private class FakeConfigFileWatcher : ConfigFileWatcher {
    private val _configChanges = MutableSharedFlow<Long?>()
    override val configChanges: Flow<Long?> = _configChanges

    private var _isWatching = false
    override val isWatching: Boolean get() = _isWatching

    var lastWatchedPath: String? = null
        private set

    override fun startWatching(workspacePath: String) {
        if (workspacePath.isNotBlank()) {
            _isWatching = true
            lastWatchedPath = workspacePath
        }
    }

    override fun stopWatching() {
        _isWatching = false
    }

    suspend fun emitChange(timestamp: Long?) {
        _configChanges.emit(timestamp)
    }
}
