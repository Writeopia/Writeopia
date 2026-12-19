package io.writeopia.api.workspaceassistant

import io.writeopia.app.dto.ai.InterviewAnswer

/**
 * The prompt of the workspace interview: what Writeopia is, the questions asked so far with their
 * answers, and the JSON to answer with: one more question, or the workspace (folders and template
 * documents). After [MAX_ANSWERS] answers the model must propose the workspace.
 */
object WorkspaceInterviewPrompt {

    /** After this many answers the interview ends with the workspace, whatever the model thinks. */
    const val MAX_ANSWERS = 6

    /** The most answers a request may carry (the app never sends more than [MAX_ANSWERS]). */
    const val MAX_REQUEST_ANSWERS = 10

    /** The longest question or answer kept in a request; longer ones are refused. */
    const val MAX_TEXT_LENGTH = 2_000

    fun mustConclude(answers: List<InterviewAnswer>): Boolean = answers.size >= MAX_ANSWERS

    private const val QUESTION_SHAPE =
        """{"type": "question", "question": "...", "options": ["...", "..."]}"""

    private const val WORKSPACE_SHAPE =
        """{"type": "workspace", "workspaceName": "...", "folders": [{"name": "...", "folders": [{"name": "...", "folders": [], "documents": []}], "documents": [{"title": "...", "blocks": [{"type": "heading", "text": "..."}, {"type": "check", "text": "..."}]}]}], "documents": []}"""

    fun build(answers: List<InterviewAnswer>, languages: List<String>, retry: Boolean = false): String {
        val conclude = mustConclude(answers)
        val language = languages.firstOrNull { it.isNotBlank() }
        val interview = answers.mapIndexed { index, item ->
            "${index + 1}. Question: ${item.question.trim()}\n   Answer: ${item.answer.trim()}"
        }.joinToString("\n")

        return buildString {
            appendLine(
                "You are the assistant of Writeopia, a note-taking and writing app with documents, " +
                    "folders, tags and AI help. A person is creating a new workspace (a space with " +
                    "its own documents and folders). You interview them, one question at a time, to " +
                    "understand how this workspace will be used; then you propose its folders, and " +
                    "the template documents worth starting from."
            )
            appendLine()
            appendLine("The interview so far:")
            appendLine(interview.ifEmpty { "(nothing yet)" })
            appendLine()
            appendLine("Rules:")
            appendLine(
                "- Ask only what changes how the workspace should be organized: its purpose, who " +
                    "uses it, the kinds of content and how they are grouped (projects, clients, " +
                    "subjects, dates...)."
            )
            appendLine("- Never ask again something already answered, even in other words.")
            appendLine(
                "- Each question is short (one sentence) and comes with 2 to 4 short options, the " +
                    "likeliest answers. Do not add an \"other\" or \"describe it\" option: the app " +
                    "adds a free-text option itself."
            )
            appendLine(
                "- Propose the workspace as soon as you know the purpose and the main kinds of " +
                    "content. Most interviews need 2 to 4 questions."
            )
            if (conclude) {
                appendLine("- You have asked enough questions: propose the workspace now.")
            }
            appendLine(
                "- The workspace: 3 to 8 top-level folders named for how this person will group " +
                    "their notes, with subfolders only where they help (at most 3 levels). Short " +
                    "names, no numbering, no emoji."
            )
            appendLine(
                "- Add a document only when it is a template the person will reuse or fill in (a " +
                    "meeting note, a daily entry, a project brief, a weekly review...), in the folder " +
                    "where it belongs. Most folders have none. A document has a title and 3 to 15 " +
                    "lines; a line's type is \"heading\", \"text\", \"bullet\" or \"check\", and its " +
                    "text is short (prompts or placeholders, never long prose)."
            )
            appendLine(
                "- Do not add a \"${WorkspaceStructureRules.TUTORIALS_FOLDER}\" folder: the app adds " +
                    "one with the tutorials of Writeopia."
            )
            appendLine("- \"workspaceName\" is a short name for the workspace, 3 to 30 characters.")
            if (language != null) {
                appendLine(
                    "- Write every text in the language of the tag \"$language\", unless the person " +
                        "answered in another language: then use theirs."
                )
            } else {
                appendLine("- Write in the language the person answered in.")
            }
            appendLine()
            appendLine("Answer with JSON only, one of:")
            if (!conclude) appendLine(QUESTION_SHAPE)
            appendLine(WORKSPACE_SHAPE)
            if (retry) {
                appendLine()
                appendLine("Your previous answer could not be read. Answer with exactly one JSON object as shown.")
            }
        }
    }
}
