package io.writeopia.persistence.room

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.room.TypeConverters
import io.writeopia.persistence.room.data.daos.DocumentTagRoomDao
import io.writeopia.persistence.room.data.daos.FolderRoomDao
import io.writeopia.persistence.room.data.daos.NotesConfigurationRoomDao
import io.writeopia.persistence.room.data.daos.TokenDao
import io.writeopia.persistence.room.data.daos.UiConfigurationRoomDao
import io.writeopia.persistence.room.data.daos.UserDao
import io.writeopia.persistence.room.data.daos.WorkspaceDao
import io.writeopia.persistence.room.data.daos.WebPresentationRoomDao
import io.writeopia.persistence.room.data.daos.WorkspaceInterviewRoomDao
import io.writeopia.persistence.room.data.entities.WorkspaceInterviewRoomEntity
import io.writeopia.persistence.room.data.entities.WebPresentationRoomEntity
import io.writeopia.persistence.room.data.entities.DocumentTagRoomEntity
import io.writeopia.persistence.room.data.entities.FolderContentSyncEntity
import io.writeopia.persistence.room.data.entities.FolderEntity
import io.writeopia.persistence.room.data.entities.NotesConfigurationEntity
import io.writeopia.persistence.room.data.entities.TokenEntity
import io.writeopia.persistence.room.data.entities.UiConfigurationRoomEntity
import io.writeopia.persistence.room.data.entities.UserEntity
import io.writeopia.persistence.room.data.entities.WorkspaceEntity
import io.writeopia.sdk.persistence.converter.IdListConverter
import io.writeopia.sdk.persistence.dao.CommentEntityDao
import io.writeopia.sdk.persistence.dao.DocumentEntityDao
import io.writeopia.sdk.persistence.dao.DocumentTagLinkDao
import io.writeopia.sdk.persistence.dao.PendingFavoriteDao
import io.writeopia.sdk.persistence.dao.StoryStepFtsDao
import io.writeopia.sdk.persistence.dao.StoryStepTombstoneDao
import io.writeopia.sdk.persistence.dao.StoryUnitEntityDao
import io.writeopia.sdk.persistence.entity.comment.CommentEntity
import io.writeopia.sdk.persistence.entity.document.DocumentEntity
import io.writeopia.sdk.persistence.entity.document.PendingFavoriteEntity
import io.writeopia.sdk.persistence.entity.story.StoryStepEntity
import io.writeopia.sdk.persistence.entity.story.StoryStepFtsEntity
import io.writeopia.sdk.persistence.entity.story.StoryStepFtsTriggers
import io.writeopia.sdk.persistence.entity.story.StoryStepTombstoneEntity
import io.writeopia.sdk.persistence.entity.tag.DocumentTagLinkEntity

// The Room compiler generates the `actual` implementations.
@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<WriteopiaApplicationDatabase> {
    override fun initialize(): WriteopiaApplicationDatabase
}

@Database(
    entities = [
        DocumentEntity::class,
        StoryStepEntity::class,
        StoryStepFtsEntity::class,
        StoryStepTombstoneEntity::class,
        PendingFavoriteEntity::class,
        CommentEntity::class,
        DocumentTagLinkEntity::class,
        DocumentTagRoomEntity::class,
        NotesConfigurationEntity::class,
        FolderEntity::class,
        FolderContentSyncEntity::class,
        UiConfigurationRoomEntity::class,
        UserEntity::class,
        TokenEntity::class,
        WorkspaceEntity::class,
        WebPresentationRoomEntity::class,
        WorkspaceInterviewRoomEntity::class,
    ],
    version = 43,
    exportSchema = false
)
@TypeConverters(IdListConverter::class)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class WriteopiaApplicationDatabase : RoomDatabase() {

    abstract fun documentDao(): DocumentEntityDao

    abstract fun storyUnitDao(): StoryUnitEntityDao

    abstract fun storyStepFtsDao(): StoryStepFtsDao

    abstract fun storyStepTombstoneDao(): StoryStepTombstoneDao

    abstract fun pendingFavoriteDao(): PendingFavoriteDao

    abstract fun commentDao(): CommentEntityDao

    abstract fun documentTagLinkDao(): DocumentTagLinkDao

    abstract fun documentTagRoomDao(): DocumentTagRoomDao

    abstract fun notesConfigurationDao(): NotesConfigurationRoomDao

    abstract fun folderRoomDao(): FolderRoomDao

    abstract fun userDao(): UserDao

    abstract fun uiConfigDao(): UiConfigurationRoomDao

    abstract fun tokenDao(): TokenDao

    abstract fun workspaceDao(): WorkspaceDao

    abstract fun webPresentationDao(): WebPresentationRoomDao

    abstract fun workspaceInterviewDao(): WorkspaceInterviewRoomDao

    companion object {
        private var instance: WriteopiaApplicationDatabase? = null

        fun database(
            databaseBuilder: Builder<WriteopiaApplicationDatabase>
        ): WriteopiaApplicationDatabase =
            instance ?: createDatabase(databaseBuilder)

        private fun createDatabase(
            databaseBuilder: Builder<WriteopiaApplicationDatabase>,
        ): WriteopiaApplicationDatabase =
            databaseBuilder
//                    .createFromAsset("WriteopiaDatabase.db")
                .addMigrations(
                    MIGRATION_29_30,
                    MIGRATION_30_31,
                    MIGRATION_31_32,
                    MIGRATION_32_33,
                    MIGRATION_33_34,
                    MIGRATION_34_35,
                    MIGRATION_35_36,
                    MIGRATION_36_37,
                    MIGRATION_37_38,
                    MIGRATION_38_39,
                    MIGRATION_39_40,
                    MIGRATION_40_41,
                    MIGRATION_41_42,
                    MIGRATION_42_43
                )
                .addCallback(FtsTriggersCallback)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
                .also { database ->
                    instance = database
                }
    }
}

/**
 * The triggers that keep the full-text index of the steps complete. Room creates the tables
 * but not these, so they are made on every open (`IF NOT EXISTS`): a fresh install gets them
 * with its first open, and a database that fell back to being recreated gets them back.
 */
private object FtsTriggersCallback : RoomDatabase.Callback() {
    override fun onOpen(connection: SQLiteConnection) {
        StoryStepFtsTriggers.create().forEach(connection::execSQL)
    }
}
