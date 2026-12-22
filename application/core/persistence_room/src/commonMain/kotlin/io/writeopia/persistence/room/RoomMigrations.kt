package io.writeopia.persistence.room

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import io.writeopia.sdk.persistence.entity.story.StoryStepFtsTriggers

val MIGRATION_29_30 = object : Migration(29, 30) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS COMMENT_ENTITY_TABLE (
                id TEXT NOT NULL PRIMARY KEY,
                conversation_id TEXT NOT NULL,
                document_id TEXT NOT NULL,
                comment_position INTEGER NOT NULL,
                text TEXT NOT NULL
            )
            """.trimIndent()
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_COMMENT_ENTITY_TABLE_document_id " +
                "ON COMMENT_ENTITY_TABLE(document_id)"
        )
    }
}

val MIGRATION_30_31 = object : Migration(30, 31) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE COMMENT_ENTITY_TABLE ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0"
        )
    }
}

// Folders now remember when they were last sent to the backend, so a sync only pushes the
// ones changed since. Existing rows start as NULL (never synced) and are sent once.
val MIGRATION_31_32 = object : Migration(31, 32) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE FOLDER_ENTITY_TABLE ADD COLUMN last_synced_at INTEGER"
        )
    }
}

// The document tags: the link rows of a document and the workspace tag catalogue.
val MIGRATION_32_33 = object : Migration(32, 33) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS DOCUMENT_TAG_LINK_TABLE (
                document_id TEXT NOT NULL,
                tag_id TEXT NOT NULL,
                PRIMARY KEY(document_id, tag_id)
            )
            """.trimIndent()
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_DOCUMENT_TAG_LINK_TABLE_document_id " +
                "ON DOCUMENT_TAG_LINK_TABLE(document_id)"
        )
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS DOCUMENT_TAG_ENTITY_TABLE (
                id TEXT NOT NULL PRIMARY KEY,
                workspace_id TEXT NOT NULL,
                name TEXT NOT NULL,
                description TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                last_updated_at INTEGER NOT NULL,
                last_synced_at INTEGER,
                deleted INTEGER NOT NULL
            )
            """.trimIndent()
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_DOCUMENT_TAG_ENTITY_TABLE_workspace_id " +
                "ON DOCUMENT_TAG_ENTITY_TABLE(workspace_id)"
        )
    }
}

// When this device last received the contents of each folder, the root included. Starts
// empty, so every folder fetches its contents again once.
val MIGRATION_33_34 = object : Migration(33, 34) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS FOLDER_CONTENT_SYNC_TABLE (
                folder_id TEXT NOT NULL,
                workspace_id TEXT NOT NULL,
                content_synced_at INTEGER NOT NULL,
                PRIMARY KEY(folder_id, workspace_id)
            )
            """.trimIndent()
        )
    }
}

/**
 * Steps carry the time of their last edit, so the sync sends only the changed ones, and the
 * steps deleted here are remembered until the backend is told.
 */
val MIGRATION_34_35 = object : Migration(34, 35) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE STORY_UNIT_ENTITY_TABLE ADD COLUMN last_updated_at INTEGER")
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS STORY_STEP_TOMBSTONE_TABLE (
                step_id TEXT NOT NULL,
                document_id TEXT NOT NULL,
                workspace_id TEXT NOT NULL,
                deleted_at INTEGER NOT NULL,
                PRIMARY KEY(step_id)
            )
            """.trimIndent()
        )
    }
}

/**
 * Story step positions are whole numbers, 10000 apart (POSITION_GAP in the SDK), in an
 * INTEGER column. The steps of each document are renumbered in their order, children among
 * their siblings. SQLite can't change the type of a column, so the table is rebuilt.
 */
val MIGRATION_35_36 = object : Migration(35, 36) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE STORY_UNIT_ENTITY_POSITIONS (
                id TEXT NOT NULL PRIMARY KEY,
                localId TEXT NOT NULL,
                type TEXT NOT NULL,
                parent_id TEXT,
                url TEXT,
                path TEXT,
                text TEXT,
                checked INTEGER,
                position INTEGER NOT NULL,
                document_id TEXT NOT NULL,
                is_group INTEGER NOT NULL,
                has_inner_steps INTEGER NOT NULL,
                background_color INTEGER,
                tags TEXT NOT NULL,
                spans TEXT NOT NULL,
                link_to_document TEXT,
                last_updated_at INTEGER
            )
            """.trimIndent()
        )
        connection.execSQL(
            """
            INSERT INTO STORY_UNIT_ENTITY_POSITIONS (
                id, localId, type, parent_id, url, path, text, checked, position, document_id,
                is_group, has_inner_steps, background_color, tags, spans, link_to_document, last_updated_at
            )
            SELECT
                s.id, s.localId, s.type, s.parent_id, s.url, s.path, s.text, s.checked,
                (
                    SELECT COUNT(*)
                    FROM STORY_UNIT_ENTITY_TABLE o
                    WHERE o.document_id = s.document_id
                      AND IFNULL(o.parent_id, '') = IFNULL(s.parent_id, '')
                      AND (o.position < s.position OR (o.position = s.position AND o.id < s.id))
                ) * 10000,
                s.document_id, s.is_group, s.has_inner_steps, s.background_color, s.tags, s.spans,
                s.link_to_document, s.last_updated_at
            FROM STORY_UNIT_ENTITY_TABLE s
            """.trimIndent()
        )
        connection.execSQL("DROP TABLE STORY_UNIT_ENTITY_TABLE")
        connection.execSQL("ALTER TABLE STORY_UNIT_ENTITY_POSITIONS RENAME TO STORY_UNIT_ENTITY_TABLE")
    }
}

/**
 * Story step positions become rank strings (`Rank` in the SDK): ten decimal digits, zero
 * padded, followed by an optional base-36 fraction, so that any two ranks compare as plain
 * text and a step can always be placed between two others without moving the rest. The steps
 * of each document are renumbered in their order, children among their siblings, to
 * `Rank.at(0)`, `Rank.at(1)`... SQLite can't change the type of a column, so the table is rebuilt.
 */
val MIGRATION_36_37 = object : Migration(36, 37) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE STORY_UNIT_ENTITY_RANKS (
                id TEXT NOT NULL PRIMARY KEY,
                localId TEXT NOT NULL,
                type TEXT NOT NULL,
                parent_id TEXT,
                url TEXT,
                path TEXT,
                text TEXT,
                checked INTEGER,
                position TEXT NOT NULL,
                document_id TEXT NOT NULL,
                is_group INTEGER NOT NULL,
                has_inner_steps INTEGER NOT NULL,
                background_color INTEGER,
                tags TEXT NOT NULL,
                spans TEXT NOT NULL,
                link_to_document TEXT,
                last_updated_at INTEGER
            )
            """.trimIndent()
        )
        connection.execSQL(
            """
            INSERT INTO STORY_UNIT_ENTITY_RANKS (
                id, localId, type, parent_id, url, path, text, checked, position, document_id,
                is_group, has_inner_steps, background_color, tags, spans, link_to_document, last_updated_at
            )
            SELECT
                s.id, s.localId, s.type, s.parent_id, s.url, s.path, s.text, s.checked,
                printf(
                    '%010d',
                    1000000 + (
                        SELECT COUNT(*)
                        FROM STORY_UNIT_ENTITY_TABLE o
                        WHERE o.document_id = s.document_id
                          AND IFNULL(o.parent_id, '') = IFNULL(s.parent_id, '')
                          AND (o.position < s.position OR (o.position = s.position AND o.id < s.id))
                    )
                ),
                s.document_id, s.is_group, s.has_inner_steps, s.background_color, s.tags, s.spans,
                s.link_to_document, s.last_updated_at
            FROM STORY_UNIT_ENTITY_TABLE s
            """.trimIndent()
        )
        connection.execSQL("DROP TABLE STORY_UNIT_ENTITY_TABLE")
        connection.execSQL("ALTER TABLE STORY_UNIT_ENTITY_RANKS RENAME TO STORY_UNIT_ENTITY_TABLE")
    }
}

/** The color of the icon of a document; the icon itself was a column already, never filled. */
val MIGRATION_37_38 = object : Migration(37, 38) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE DOCUMENT_ENTITY_TABLE ADD COLUMN icon_tint INTEGER")
    }
}

/**
 * The favorites changed here that the backend has not been told about yet, one row per
 * document (PendingFavoriteEntity in the persistence plugin).
 */
val MIGRATION_38_39 = object : Migration(38, 39) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS PENDING_FAVORITE_TABLE (
                document_id TEXT NOT NULL,
                workspace_id TEXT NOT NULL,
                favorite INTEGER NOT NULL,
                changed_at INTEGER NOT NULL,
                PRIMARY KEY(document_id)
            )
            """.trimIndent()
        )
    }
}

/**
 * The full-text index of the story steps (StoryStepFtsEntity in the persistence plugin), for
 * the global search to find words inside the documents, like the SQLDelight database. Created
 * as Room creates it, then filled from the steps; the triggers keep it complete from then on.
 */
val MIGRATION_39_40 = object : Migration(39, 40) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(STORY_STEP_FTS_CREATE)
        StoryStepFtsTriggers.rebuild().forEach(connection::execSQL)
        StoryStepFtsTriggers.create().forEach(connection::execSQL)
    }
}

/** How far each step is shifted to the right, 0 to 2 (StoryStep.depth); existing steps keep no shift. */
val MIGRATION_40_41 = object : Migration(40, 41) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE STORY_UNIT_ENTITY_TABLE ADD COLUMN depth INTEGER NOT NULL DEFAULT 0")
    }
}

/** The local copy of the published presentations (WebPresentationRoomEntity). */
val MIGRATION_41_42 = object : Migration(41, 42) {
    override fun migrate(connection: SQLiteConnection) {
        // What Room generates for WebPresentationRoomEntity, word for word.
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `WEB_PRESENTATION_ENTITY_TABLE` (`id` TEXT NOT NULL, " +
                "`workspace_id` TEXT NOT NULL, `document_id` TEXT NOT NULL, `folder_id` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `url` TEXT NOT NULL, `favorite` INTEGER NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `pending_folder` INTEGER NOT NULL, " +
                "`pending_favorite` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_WEB_PRESENTATION_ENTITY_TABLE_workspace_id` " +
                "ON `WEB_PRESENTATION_ENTITY_TABLE` (`workspace_id`)"
        )
    }
}

/** What Room generates for StoryStepFtsEntity (`createAllTables`), word for word, so the schema check passes. */
private const val STORY_STEP_FTS_CREATE =
    "CREATE VIRTUAL TABLE IF NOT EXISTS `STORY_STEP_FTS_TABLE` USING FTS4(`text` TEXT NOT NULL, `id` TEXT NOT NULL, `document_id` TEXT NOT NULL, `position` TEXT NOT NULL, tokenize=unicode61, notindexed=`id`, notindexed=`document_id`, notindexed=`position`)"

/** The workspace interview of each user (WorkspaceInterviewRoomEntity). */
val MIGRATION_42_43 = object : Migration(42, 43) {
    override fun migrate(connection: SQLiteConnection) {
        // What Room generates for WorkspaceInterviewRoomEntity, word for word.
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `WORKSPACE_INTERVIEW_ENTITY_TABLE` (`user_id` TEXT NOT NULL, " +
                "`state_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`user_id`))"
        )
    }
}
