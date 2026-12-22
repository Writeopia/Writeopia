package io.writeopia.workspaceassistant

import io.writeopia.common.utils.persistence.daos.WorkspaceInterviewCommonDao
import io.writeopia.persistence.room.injection.AppRoomDaosInjection

actual fun workspaceInterviewDao(): WorkspaceInterviewCommonDao =
    AppRoomDaosInjection.singleton().provideWorkspaceInterviewDao()
