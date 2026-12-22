package io.writeopia.core.presentations

import io.writeopia.common.utils.persistence.daos.LocalWebPresentation
import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao

/** The local copies kept in memory only: the web app, and the tests. */
class InMemoryWebPresentationDao : WebPresentationCommonDao {
    private val rows = mutableMapOf<String, LocalWebPresentation>()

    override suspend fun byWorkspace(workspaceId: String): List<LocalWebPresentation> =
        rows.values.filter { it.workspaceId == workspaceId }

    override suspend fun upsert(presentations: List<LocalWebPresentation>) {
        presentations.forEach { rows[it.id] = it }
    }

    override suspend fun delete(ids: Collection<String>) {
        ids.forEach(rows::remove)
    }
}
