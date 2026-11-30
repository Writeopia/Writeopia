package io.writeopia.notemenu.viewmodel

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
class FolderPresentationsTest {

    private val online = Workspace(
        id = "w1",
        userId = "u1",
        name = "Team",
        lastSync = Instant.fromEpochMilliseconds(0),
        selected = true,
        role = "ADMIN"
    )

    private fun presentation(id: String, folderId: String) =
        """{"id":"$id","documentId":"d","folderId":"$folderId","title":"$id","url":"https://pages.test/$id",""" +
            """"sizeBytes":1,"createdAt":1,"updatedAt":1}"""

    private val requests = mutableListOf<String>()

    private val api = WebPresentationsApi(
        HttpClient(
            MockEngine { request ->
                requests.add("${request.method.value} ${request.url.encodedPath}")
                if (request.method == HttpMethod.Get) {
                    respond(
                        """{"presentations":[${presentation("inTalks", "talks")},${presentation("atTop", "root")},""" +
                            """${presentation("orphan", "deleted-folder")}]}""",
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

    private fun auth(workspace: Workspace, tier: Tier): AuthRepository = mockk(relaxed = true) {
        every { listenForWorkspace() } returns MutableStateFlow(workspace)
        coEvery { getWorkspace() } returns workspace
        coEvery { getUser() } returns WriteopiaUser(id = "u1", email = "u@w.io", name = "U", tier = tier)
    }

    private fun kotlinx.coroutines.test.TestScope.folder(folderId: String?, tier: Tier = Tier.PREMIUM, workspace: Workspace = online) =
        FolderPresentations(
            scope = backgroundScope,
            api = api,
            authRepository = auth(workspace, tier),
            folderId = folderId,
            folderExists = { id -> id == "talks" },
            dispatcher = UnconfinedTestDispatcher(testScheduler),
        ).also { it.start() }

    @Test
    fun `a folder shows the presentations published into it`() = runTest {
        val talks = folder("talks")

        assertEquals(listOf("inTalks"), talks.presentations.first { it.isNotEmpty() }.map { it.id })
    }

    @Test
    fun `the top level also shows the presentations whose folder is gone`() = runTest {
        val top = folder("root")

        assertEquals(setOf("atTop", "orphan"), top.presentations.first { it.isNotEmpty() }.map { it.id }.toSet())
    }

    @Test
    fun `unpublishing takes the card away`() = runTest {
        val talks = folder("talks")
        val card = talks.presentations.first { it.isNotEmpty() }.single()

        talks.unpublish(card)

        talks.presentations.first { it.isEmpty() }
        assertTrue(requests.contains("DELETE /api/docs/workspace/w1/web-presentation/inTalks"))
    }

    @Test
    fun `favorites, tags, free accounts and the offline workspace ask for nothing`() = runTest {
        folder(null)
        folder("talks", tier = Tier.FREE)
        folder("talks", workspace = Workspace.disconnectedWorkspace())

        assertTrue(requests.isEmpty())
    }
}
