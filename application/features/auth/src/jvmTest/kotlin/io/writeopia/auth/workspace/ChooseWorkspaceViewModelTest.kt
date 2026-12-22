package io.writeopia.auth.workspace

import io.mockk.coEvery
import io.mockk.mockk
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ChooseWorkspaceViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var authRepository: AuthRepository

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = mockk(relaxed = true)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = ChooseWorkspaceViewModel(
        authRepository = authRepository,
        workspaceApi = mockk(relaxed = true),
        configRepository = mockk(relaxed = true),
        notesUseCase = mockk(relaxed = true),
        localAiRepository = mockk(relaxed = true),
    )

    @Test
    fun `a sign out that throws ends as an error, and can be tried again`() = runTest(testDispatcher) {
        coEvery { authRepository.logout() } throws IllegalStateException("database closed")
        var signedOut = false
        val viewModel = viewModel()

        viewModel.signOut { signedOut = true }
        advanceUntilIdle()

        assertIs<ResultData.Error<Unit>>(viewModel.signOutState.value)
        assertFalse(signedOut)

        coEvery { authRepository.logout() } returns ResultData.Complete(true)
        viewModel.signOut { signedOut = true }
        advanceUntilIdle()

        assertIs<ResultData.Complete<Unit>>(viewModel.signOutState.value)
        assertTrue(signedOut)
    }
}
