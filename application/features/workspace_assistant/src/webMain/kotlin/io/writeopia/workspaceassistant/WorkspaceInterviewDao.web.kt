package io.writeopia.workspaceassistant

import io.writeopia.common.utils.persistence.daos.WorkspaceInterviewCommonDao

actual fun workspaceInterviewDao(): WorkspaceInterviewCommonDao = InMemoryWorkspaceInterviewDao()
