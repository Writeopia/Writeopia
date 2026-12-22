@file:OptIn(ExperimentalTime::class)

package io.writeopia.sdk.persistence.core.tracker

import io.writeopia.sdk.model.document.DocumentInfo
import io.writeopia.sdk.models.document.MenuItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class StoryStepSyncMetadataTest {

    @Test
    fun `the live step sync sends the document's folder and details, never its favorite`() {
        val info = DocumentInfo(
            id = "doc",
            title = "Notes",
            createdAt = Instant.fromEpochMilliseconds(10),
            lastUpdatedAt = Instant.fromEpochMilliseconds(20),
            lastSyncedAt = null,
            isLocked = true,
            parentId = "writeopiaFolder",
            icon = MenuItem.Icon("star", 3),
            isFavorite = true,
            userId = "user",
            companyId = null,
        )

        val api = info.toMetadataApi("workspace")

        assertEquals("doc", api.id)
        assertEquals("workspace", api.workspaceId)
        assertEquals("writeopiaFolder", api.parentId)
        assertEquals("Notes", api.title)
        assertEquals(10L, api.createdAt)
        assertTrue(api.isLocked)
        assertEquals("star", api.icon?.label)
        assertFalse(api.isFavorite)
        assertTrue(api.content.isEmpty())
    }
}
