@file:OptIn(ExperimentalTime::class)

package io.writeopia.editor.features.presentation

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.coEvery
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.mockk.mockk
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.presentations.PresentationException
import io.writeopia.core.presentations.PresentationGenerator
import io.writeopia.core.presentations.PresentationsStore
import io.writeopia.editor.features.presentation.viewmodel.PresentationsController
import io.writeopia.editor.features.presentation.viewmodel.PresentationsSource
import io.writeopia.model.AiProvider
import io.writeopia.sdk.models.presentation.Presentation
import io.writeopia.sdk.models.presentation.Slide
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Keeps presentations in memory and makes a fixed one, standing for the backend or the local AI. */
private class FakePresentations(var answer: Presentation? = null, var failure: String? = null) : PresentationsStore, PresentationGenerator {
    val saved = mutableListOf<Presentation>()
    val generatedFor = mutableListOf<String>()

    override suspend fun presentations(documentId: String, workspaceId: String) =
        ResultData.Complete(
            saved.filter {
                it.documentId == documentId && it.workspaceId == workspaceId
            }.sortedByDescending { it.createdAt }
        )

    override suspend fun presentation(id: String, workspaceId: String) = ResultData.Complete(saved.firstOrNull { it.id == id })

    override suspend fun deletePresentation(id: String, workspaceId: String): ResultData<Unit> {
        saved.removeAll { it.id == id }
        return ResultData.Complete(Unit)
    }

    override suspend fun savePresentation(presentation: Presentation): ResultData<Unit> {
        saved.removeAll { it.id == presentation.id }
        saved.add(presentation)
        return ResultData.Complete(Unit)
    }

    override suspend fun generatePresentation(documentId: String, workspaceId: String): ResultData<Presentation> {
        generatedFor.add(documentId)
        failure?.let { return ResultData.Error(PresentationException(it)) }
        val presentation = answer ?: return ResultData.Error(PresentationException("nothing"))
        savePresentation(presentation)
        return ResultData.Complete(presentation)
    }
}

class PresentationsControllerTest {

    /** Runs the AI tasks right away, instead of in the background like the app does. */
    private fun TestScope.aiTasks() = AiTaskManager(
        dispatcher = UnconfinedTestDispatcher(testScheduler),
        scope = backgroundScope,
        autoRemoveDelayMs = 0
    )

    private fun presentation(workspaceId: String) = Presentation(
        documentId = "d1",
        workspaceId = workspaceId,
        title = "Sky",
        createdAt = Instant.fromEpochMilliseconds(1),
        slides = listOf(Slide("Sky"), Slide("Bye"))
    )

    private fun auth(workspace: Workspace?, tier: Tier): AuthRepository = mockk(relaxed = true) {
        coEvery { getWorkspace() } returns workspace
        coEvery { getUser() } returns WriteopiaUser(id = "u1", email = "u@w.io", name = "U", tier = tier)
    }

    private val online = Workspace(
        id = "w1",
        userId = "u1",
        name = "Team",
        lastSync = Instant.fromEpochMilliseconds(0),
        selected = true,
        role = "ADMIN"
    )

    @Test
    fun `an online premium workspace uses the cloud`() = runTest(UnconfinedTestDispatcher()) {
        val cloud = FakePresentations(answer = presentation("w1"))
        val local = FakePresentations()
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = { PresentationsSource.Local(local, local) },
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        assertTrue(controller.isAvailable.value)
        controller.openDialog()
        assertTrue(controller.showDialog.value)
        controller.generate()

        assertEquals(listOf("d1"), cloud.generatedFor)
        assertTrue(local.generatedFor.isEmpty())
        assertEquals("Sky", controller.generated.value?.title)
        assertEquals(listOf("Sky"), controller.presentations.value.map { it.title })
        assertFalse(controller.isGenerating.value)
        assertNull(controller.error.value)
    }

    @Test
    fun `the local AI picked in the settings is used online too`() = runTest(UnconfinedTestDispatcher()) {
        val cloud = FakePresentations(answer = presentation("w1"))
        val local = FakePresentations(answer = presentation("w1"))
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = { PresentationsSource.Local(local, local) },
            selectedProvider = { AiProvider.LOCAL },
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        controller.generate()

        assertEquals(listOf("d1"), local.generatedFor)
        assertTrue(cloud.generatedFor.isEmpty())
    }

    @Test
    fun `the local AI picked without a model falls back to the cloud`() = runTest(UnconfinedTestDispatcher()) {
        val cloud = FakePresentations(answer = presentation("w1"))
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = { null },
            selectedProvider = { AiProvider.LOCAL },
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        controller.generate()

        assertEquals(listOf("d1"), cloud.generatedFor)
    }

    @Test
    fun `picking another provider in the settings changes the source`() = runTest(UnconfinedTestDispatcher()) {
        val cloud = FakePresentations(answer = presentation("w1"))
        val local = FakePresentations(answer = presentation("w1"))
        var provider = AiProvider.CLOUD
        val changes = MutableSharedFlow<AiProvider>(extraBufferCapacity = 1)
        // The listener of the changes never ends, so it runs in the background scope
        val controller = PresentationsController(
            scope = backgroundScope,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = { PresentationsSource.Local(local, local) },
            selectedProvider = { provider },
            providerChanges = changes,
            aiTaskManager = aiTasks(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        controller.generate()
        assertEquals(listOf("d1"), cloud.generatedFor)

        provider = AiProvider.LOCAL
        changes.emit(AiProvider.LOCAL)
        controller.generate()

        assertEquals(listOf("d1"), local.generatedFor)
        assertEquals(listOf("d1"), cloud.generatedFor, "the cloud wasn't asked again")
    }

    @Test
    fun `an online workspace without premium asks for premium instead of a dialog`() = runTest(UnconfinedTestDispatcher()) {
        val cloud = FakePresentations()
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.FREE),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = null,
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        assertTrue(controller.isAvailable.value, "the button shows, the dialog explains")
        controller.openDialog()

        assertTrue(controller.premiumRequested.value)
        assertFalse(controller.showDialog.value)
    }

    @Test
    fun `the offline workspace uses the local AI and stays hidden without a model`() = runTest(UnconfinedTestDispatcher()) {
        val local = FakePresentations(answer = presentation(Workspace.disconnectedWorkspace().id))
        val withModel = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(Workspace.disconnectedWorkspace(), Tier.FREE),
            cloud = { error("the cloud isn't used offline") },
            local = { PresentationsSource.Local(local, local) },
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        assertTrue(withModel.isAvailable.value)
        withModel.generate()
        assertEquals(listOf("d1"), local.generatedFor)
        assertEquals(1, local.saved.size)

        val withoutModel = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(Workspace.disconnectedWorkspace(), Tier.FREE),
            cloud = { error("the cloud isn't used offline") },
            local = { null },
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        assertFalse(withoutModel.isAvailable.value)
    }

    @Test
    fun `errors are shown and a presentation can be deleted`() = runTest(UnconfinedTestDispatcher()) {
        val cloud = FakePresentations(failure = "AI didn't return any slide")
        cloud.saved.add(presentation("w1"))
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = null,
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        controller.load()
        assertEquals(1, controller.presentations.value.size)

        controller.generate()
        assertEquals("AI didn't return any slide", controller.error.value)
        assertNull(controller.generated.value)

        controller.delete(controller.presentations.value.single())
        assertTrue(controller.presentations.value.isEmpty())
        assertTrue(cloud.saved.isEmpty())
    }

    @Test
    fun `the generation is an AI task that can be cancelled from outside the editor`() = runTest(UnconfinedTestDispatcher()) {
        val cloud = FakePresentations()
        // Never answers, like a slow AI
        val slow = object : PresentationGenerator {
            override suspend fun generatePresentation(documentId: String, workspaceId: String): ResultData<Presentation> =
                awaitCancellation()
        }
        val aiTasks = aiTasks()
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, slow) },
            local = null,
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks,
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        controller.generate()

        val task = aiTasks.tasks.value.single()
        assertEquals(AiTaskType.PRESENTATION, task.type)
        assertEquals(AiTaskStatus.RUNNING, task.status)
        assertTrue(controller.isGenerating.value)

        // What the Cancel action of the Android notification does
        aiTasks.cancelTask(task.id)

        assertFalse(controller.isGenerating.value)
        assertNull(controller.generated.value)
        assertNull(controller.error.value)
    }

    @Test
    fun `a presentation picked in the search opens from the cloud or the device`() = runTest(UnconfinedTestDispatcher()) {
        val cloud = FakePresentations()
        val local = FakePresentations()
        val inCloud = presentation("w1").copy(id = "cloud-p", title = "Cloud")
        val onDevice = presentation("w1").copy(id = "local-p", title = "Device")
        cloud.savePresentation(inCloud)
        local.savePresentation(onDevice)

        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = null,
            localStore = local,
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        controller.openPresentation("cloud-p")
        assertEquals("Cloud", controller.generated.value?.title)
        controller.consumeGenerated()

        controller.openPresentation("local-p")
        assertEquals("Device", controller.generated.value?.title)
        controller.consumeGenerated()

        controller.openPresentation("missing")
        assertNull(controller.generated.value)
        assertEquals("The presentation was not found.", controller.error.value)
    }

    private fun webApi(requests: MutableList<String>) = WebPresentationsApi(
        HttpClient(
            MockEngine { request ->
                requests.add("${request.method.value} ${request.url.encodedPath}")
                if (request.method == HttpMethod.Get) {
                    respond(
                        """{"presentations":[{"id":"wp1","documentId":"d1","title":"Sky","url":"https://pages.test/wp1",""" +
                            """"sizeBytes":1,"createdAt":1,"updatedAt":1}]}""",
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json")
                    )
                } else {
                    respond("", HttpStatusCode.OK)
                }
            }
        ),
        "https://api.test"
    )

    @Test
    fun `the dialog lists the pages published by Claude Code and can take one down`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val cloud = FakePresentations()
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = null,
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            webPresentations = webApi(requests),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        controller.openDialog()
        // The client answers on a thread of its own: wait for it.
        assertEquals(listOf("wp1"), controller.published.first { it.isNotEmpty() }.map { it.id })

        controller.unpublish(controller.published.value.single())
        controller.published.first { it.isEmpty() }
        assertEquals("DELETE /api/docs/workspace/w1/web-presentation/wp1", requests.last())
    }

    @Test
    fun `the offline workspace asks nothing about published pages`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val local = FakePresentations()
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(Workspace.disconnectedWorkspace(), Tier.FREE),
            cloud = null,
            local = { PresentationsSource.Local(local, local) },
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            webPresentations = webApi(requests),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        controller.openDialog()
        assertTrue(controller.published.value.isEmpty())
        assertTrue(requests.isEmpty())
    }

    /** The backend's generate route: answers with a published page, or with [failure]. */
    private fun generatingApi(requests: MutableList<String>, failure: String? = null) = WebPresentationsApi(
        HttpClient(
            MockEngine { request ->
                requests.add("${request.method.value} ${request.url.encodedPath}")
                when {
                    request.method == HttpMethod.Get -> respond(
                        """{"presentations":[]}""",
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json")
                    )

                    failure != null -> respond(
                        """{"error":"$failure"}""",
                        HttpStatusCode.NotFound,
                        headersOf(HttpHeaders.ContentType, "application/json")
                    )

                    else -> respond(
                        """{"presentation":{"id":"wp2","documentId":"d1","folderId":"f1","title":"Sky",""" +
                            """"url":"https://pages.test/wp2","sizeBytes":1,"createdAt":5,"updatedAt":5}}""",
                        HttpStatusCode.Created,
                        headersOf(HttpHeaders.ContentType, "application/json")
                    )
                }
            }
        ),
        "https://api.test"
    )

    @Test
    fun `with the cloud AI a new presentation is a published web page`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val cloud = FakePresentations(answer = presentation("w1"))
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = null,
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            webPresentations = generatingApi(requests),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        assertTrue(controller.publishesOnWeb.value)

        controller.generate()

        // The client answers on a thread of its own: wait for it.
        val page = controller.publishedPage.first { it != null }!!
        assertEquals("https://pages.test/wp2", page.url)
        assertEquals("f1", page.folderId)
        assertEquals(listOf("wp2"), controller.published.value.map { it.id })
        assertTrue(requests.contains("POST /api/docs/workspace/w1/document/d1/web-presentations/generate"))
        // No slides of the app are made.
        assertTrue(cloud.generatedFor.isEmpty())
        assertNull(controller.generated.value)
        controller.isGenerating.first { !it }

        controller.consumePublishedPage()
        assertNull(controller.publishedPage.value)
    }

    @Test
    fun `a page the cloud AI could not make shows the reason`() = runTest(UnconfinedTestDispatcher()) {
        val cloud = FakePresentations()
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(online, Tier.PREMIUM),
            cloud = { PresentationsSource.Cloud(cloud, cloud) },
            local = null,
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            webPresentations = generatingApi(mutableListOf(), failure = "Sync it and try again."),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        controller.generate()

        assertEquals("Sync it and try again.", controller.error.first { it != null })
        controller.isGenerating.first { !it }
        assertTrue(controller.published.value.isEmpty())
        assertNull(controller.publishedPage.value)
    }

    @Test
    fun `the local AI still makes slides of the app`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val local = FakePresentations(answer = presentation(Workspace.disconnectedWorkspace().id))
        val controller = PresentationsController(
            scope = this,
            documentId = { "d1" },
            authRepository = auth(Workspace.disconnectedWorkspace(), Tier.FREE),
            cloud = null,
            local = { PresentationsSource.Local(local, local) },
            providerChanges = emptyFlow(),
            aiTaskManager = aiTasks(),
            webPresentations = generatingApi(requests),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        assertFalse(controller.publishesOnWeb.value)

        controller.generate()

        assertEquals(listOf("d1"), local.generatedFor)
        assertEquals("Sky", controller.generated.value?.title)
        assertTrue(requests.isEmpty())
    }
}
