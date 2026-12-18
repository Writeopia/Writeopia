package io.writeopia.api.workspaceassistant

import io.writeopia.app.dto.ai.InterviewAnswer

/**
 * The prompt of the workspace interview: what Writeopia is, the questions asked so far with their
 * answers, and the JSON to answer with. After [MAX_ANSWERS] answers the model must conclude.
 */
object WorkspaceInterviewPrompt {

    /** After this many answers the interview ends with the summary, whatever the model thinks. */
    const val MAX_ANSWERS = 6

    /** The most answers a request may carry (the app never sends more than [MAX_ANSWERS]). */
    const val MAX_REQUEST_ANSWERS = 10

    /** The longest question or answer kept in a request; longer ones are refused. */
    const val MAX_TEXT_LENGTH = 2_000

    fun mustConclude(answers: List<InterviewAnswer>): Boolean = answers.size >= MAX_ANSWERS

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
                    "understand how this workspace will be used, so it can be organized for them."
            )
            appendLine()
            appendLine("The interview so far:")
            appendLine(interview.ifEmpty { "(nothing yet)" })
            appendLine()
            appendLine("Rules:")
            appendLine("- Ask only what changes how the workspace should be organized: its purpose, who uses it, the kinds of content and how they are grouped (projects, clients, subjects, dates...).")
            appendLine("- Never ask again something already answered, even in other words.")
            appendLine("- Each question is short (one sentence) and comes with 2 to 4 short options, the likeliest answers. Do not add an \"other\" or \"describe it\" option: the app adds a free-text option itself.")
            appendLine("- Conclude as soon as you know the purpose and the main kinds of content. Most interviews need 2 to 4 questions.")
            if (conclude) {
                appendLine("- You have asked enough questions: conclude now with the summary.")
            }
            appendLine("- The summary speaks to the person (\"You will use...\"), in 2 to 3 sentences. \"learned\" holds 2 to 5 short points of what you understood. \"workspaceName\" is a short name for the workspace, 3 to 30 characters.")
            if (language != null) {
                appendLine("- Write every text in the language of the tag \"$language\", unless the person answered in another language: then use theirs.")
            } else {
                appendLine("- Write in the language the person answered in.")
            }
            appendLine()
            appendLine("Answer with JSON only, one of:")
            if (!conclude) {
                appendLine("{\"type\": \"question\", \"question\": \"...\", \"options\": [\"...\", \"...\"]}")
            }
            appendLine("{\"type\": \"summary\", \"summary\": \"...\", \"learned\": [\"...\"], \"workspaceName\": \"...\"}")
            if (retry) {
                appendLine()
                appendLine("Your previous answer could not be read. Answer with exactly one JSON object as shown.")
            }
        }
    }
}
