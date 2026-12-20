package io.writeopia.app.dto.ai

import kotlinx.serialization.Serializable

/** One question of the workspace interview and what the person answered. */
@Serializable
data class InterviewAnswer(
    val question: String,
    val answer: String,
)

/**
 * The workspace interview so far: every question asked when creating a workspace and its answer,
 * in order, and the person's languages (BCP 47 tags, preferred first), so the AI asks in them.
 */
@Serializable
data class WorkspaceInterviewRequest(
    val answers: List<InterviewAnswer>,
    val languages: List<String> = emptyList(),
)

/**
 * What the AI does next: either one more [question] with its [options] (the app adds the free-text
 * option itself), or, once it knows enough, the [structure] of the workspace it proposes and a
 * name for it ([workspaceName]). [error] when it could do neither.
 */
@Serializable
data class WorkspaceInterviewResponse(
    val question: String? = null,
    val options: List<String> = emptyList(),
    val structure: WorkspaceStructure? = null,
    val workspaceName: String? = null,
    val error: String? = null,
)

/**
 * The folders and documents of a new workspace, as the AI proposed them. The backend always adds a
 * "Tutorials" folder of its own beside them, holding the tutorials of Writeopia.
 */
@Serializable
data class WorkspaceStructure(
    val folders: List<FolderTemplate> = emptyList(),
    val documents: List<DocumentTemplate> = emptyList(),
)

/** A folder with the folders and documents inside it. */
@Serializable
data class FolderTemplate(
    val name: String,
    val folders: List<FolderTemplate> = emptyList(),
    val documents: List<DocumentTemplate> = emptyList(),
)

/** A document to start from (a template): its title and its first lines. */
@Serializable
data class DocumentTemplate(
    val title: String,
    val blocks: List<TemplateBlock> = emptyList(),
)

/** One line of a template: [type] is `heading`, `text`, `bullet` or `check`. */
@Serializable
data class TemplateBlock(
    val type: String = TYPE_TEXT,
    val text: String = "",
) {
    companion object {
        const val TYPE_HEADING = "heading"
        const val TYPE_TEXT = "text"
        const val TYPE_BULLET = "bullet"
        const val TYPE_CHECK = "check"
    }
}

/** Creates the workspace named [name] with [structure] (and the Tutorials folder). */
@Serializable
data class CreateWorkspaceFromInterviewRequest(
    val name: String,
    val structure: WorkspaceStructure,
)

@Serializable
data class CreateWorkspaceFromInterviewResponse(
    val workspaceId: String? = null,
    val error: String? = null,
)
