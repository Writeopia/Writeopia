package io.writeopia.workspaceassistant

import io.writeopia.common.utils.persistence.daos.WorkspaceInterviewCommonDao
import io.writeopia.sqldelight.dao.WorkspaceInterviewSqlDelightDao
import io.writeopia.sqldelight.di.WriteopiaDbInjector

actual fun workspaceInterviewDao(): WorkspaceInterviewCommonDao =
    WorkspaceInterviewSqlDelightDao(WriteopiaDbInjector.singleton()?.database)
