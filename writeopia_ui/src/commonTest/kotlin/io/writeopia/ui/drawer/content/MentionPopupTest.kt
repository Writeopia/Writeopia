package io.writeopia.ui.drawer.content

import io.writeopia.ui.drawer.content.MentionDetectionResult
import io.writeopia.ui.drawer.content.detectMentionState
import kotlin.test.Test
import kotlin.test.assertEquals

class MentionPopupTest {
    @Test
    fun `detectMentionState activates when at symbol typed at start of line`() {
        val result = detectMentionState(
            text = "@",
            cursorPos = 1,
            sizeDifference = 1,
            isPopupCurrentlyShown = false,
            currentStartPosition = -1,
        )

        assertEquals(MentionDetectionResult.Active(startPosition = 0, filter = ""), result)
    }

    @Test
    fun `detectMentionState activates when at symbol typed after space`() {
        val result = detectMentionState(
            text = "Hello @",
            cursorPos = 7,
            sizeDifference = 1,
            isPopupCurrentlyShown = false,
            currentStartPosition = -1,
        )

        assertEquals(MentionDetectionResult.Active(startPosition = 6, filter = ""), result)
    }

    @Test
    fun `detectMentionState ignores at symbol inside an email`() {
        val result = detectMentionState(
            text = "user@",
            cursorPos = 5,
            sizeDifference = 1,
            isPopupCurrentlyShown = false,
            currentStartPosition = -1,
        )

        assertEquals(MentionDetectionResult.Unchanged, result)
    }

    @Test
    fun `detectMentionState updates filter while typing after at symbol`() {
        val result = detectMentionState(
            text = "Hello @al",
            cursorPos = 9,
            sizeDifference = 1,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
        )

        assertEquals(MentionDetectionResult.Active(startPosition = 6, filter = "al"), result)
    }

    @Test
    fun `detectMentionState dismisses when space typed after at symbol`() {
        val result = detectMentionState(
            text = "Hello @al ",
            cursorPos = 10,
            sizeDifference = 1,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
        )

        assertEquals(MentionDetectionResult.Dismissed, result)
    }

    @Test
    fun `detectMentionState dismisses when at symbol is deleted`() {
        val result = detectMentionState(
            text = "Hello ",
            cursorPos = 6,
            sizeDifference = -1,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
        )

        assertEquals(MentionDetectionResult.Dismissed, result)
    }

    @Test
    fun `detectMentionState keeps the popup when the caret moves inside the token`() {
        // Caret between the filter letters: "Hello @a|l".
        val result = detectMentionState(
            text = "Hello @al",
            cursorPos = 8,
            sizeDifference = 0,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
        )

        assertEquals(MentionDetectionResult.Unchanged, result)
    }

    @Test
    fun `detectMentionState keeps the popup with the caret right after the token`() {
        val result = detectMentionState(
            text = "Hello @al",
            cursorPos = 9,
            sizeDifference = 0,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
        )

        assertEquals(MentionDetectionResult.Unchanged, result)
    }

    @Test
    fun `detectMentionState keeps the popup with the caret right after the at symbol`() {
        val result = detectMentionState(
            text = "Hello @al",
            cursorPos = 7,
            sizeDifference = 0,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
        )

        assertEquals(MentionDetectionResult.Unchanged, result)
    }

    @Test
    fun `detectMentionState dismisses when the caret moves before the token`() {
        val result = detectMentionState(
            text = "Hello @al",
            cursorPos = 0,
            sizeDifference = 0,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
        )

        assertEquals(MentionDetectionResult.Dismissed, result)
    }

    @Test
    fun `detectMentionState dismisses when the caret sits on the at symbol`() {
        val result = detectMentionState(
            text = "Hello @al",
            cursorPos = 6,
            sizeDifference = 0,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
        )

        assertEquals(MentionDetectionResult.Dismissed, result)
    }

    @Test
    fun `detectMentionState dismisses when the caret moves past the token`() {
        val result = detectMentionState(
            text = "Hello @al rest",
            cursorPos = 11,
            sizeDifference = 0,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
        )

        assertEquals(MentionDetectionResult.Dismissed, result)
    }

    @Test
    fun `detectMentionState does not open the popup on a caret move`() {
        val result = detectMentionState(
            text = "Hello @al",
            cursorPos = 9,
            sizeDifference = 0,
            isPopupCurrentlyShown = false,
            currentStartPosition = -1,
        )

        assertEquals(MentionDetectionResult.Unchanged, result)
    }

    @Test
    fun `detectMentionState dismisses when the recorded token start is stale`() {
        val result = detectMentionState(
            text = "Hello @al",
            cursorPos = 9,
            sizeDifference = 0,
            isPopupCurrentlyShown = true,
            currentStartPosition = 2,
        )

        assertEquals(MentionDetectionResult.Dismissed, result)
    }

    @Test
    fun `detectMentionState dismisses when a range selection leaves the token`() {
        val result = detectMentionState(
            text = "Hello @al rest",
            cursorPos = 9,
            sizeDifference = 0,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
            selectionEnd = 14,
        )

        assertEquals(MentionDetectionResult.Dismissed, result)
    }

    @Test
    fun `isInsideActiveMentionToken accepts a caret right after the filter`() {
        assertEquals(true, isInsideActiveMentionToken("Hello @al", tokenStart = 6, cursorPos = 9))
    }

    @Test
    fun `isInsideActiveMentionToken rejects a caret past the token`() {
        assertEquals(false, isInsideActiveMentionToken("Hello @al ", tokenStart = 6, cursorPos = 10))
    }

    @Test
    fun `isInsideActiveMentionToken rejects a token that does not start with at`() {
        assertEquals(false, isInsideActiveMentionToken("Hello al", tokenStart = 6, cursorPos = 8))
    }

    @Test
    fun `detectMentionState searches again when an equal-length edit replaces the filter`() {
        // "@al" replaced by "@bo": the length did not change, but the text did.
        val result = detectMentionState(
            text = "Hello @bo",
            cursorPos = 9,
            sizeDifference = 0,
            isPopupCurrentlyShown = false,
            currentStartPosition = -1,
            textChanged = true,
        )

        assertEquals(MentionDetectionResult.Active(startPosition = 6, filter = "bo"), result)
    }

    @Test
    fun `detectMentionState keeps a caret-only move unchanged when the text did not change`() {
        val result = detectMentionState(
            text = "Hello @al",
            cursorPos = 8,
            sizeDifference = 0,
            isPopupCurrentlyShown = true,
            currentStartPosition = 6,
            textChanged = false,
        )

        assertEquals(MentionDetectionResult.Unchanged, result)
    }

    @Test
    fun `mentionTokenEnd stops before the text that follows the token`() {
        assertEquals(9, mentionTokenEnd("Hello @al, rest", tokenStart = 6))
        assertEquals(12, mentionTokenEnd("Hello @alice rest", tokenStart = 6))
        assertEquals(9, mentionTokenEnd("Hello @al", tokenStart = 6))
    }

    @Test
    fun `mentionTokenEnd accepts the hyphen and underscore of a username`() {
        assertEquals(11, mentionTokenEnd("Hi @an-na_x!", tokenStart = 3))
    }

    @Test
    fun `mentionTokenEnd falls back to the text length for a stale token start`() {
        assertEquals(5, mentionTokenEnd("Hello", tokenStart = 42))
    }

    @Test
    fun `insertMention adds a space after the mention and leaves the caret after it`() {
        val insertion = insertMention("Hello @al", tokenStart = 6, username = "alice")

        assertEquals("Hello @alice ", insertion.text)
        assertEquals(13, insertion.cursorPos)
        assertEquals(9, insertion.replacedEnd)
    }

    @Test
    fun `insertMention reuses the space that already follows the token`() {
        val insertion = insertMention("Hello @al rest", tokenStart = 6, username = "alice")

        assertEquals("Hello @alice rest", insertion.text)
        assertEquals(13, insertion.cursorPos)
        assertEquals(9, insertion.replacedEnd)
    }

    @Test
    fun `insertMention does not add a second space when one already follows the mention`() {
        val insertion = insertMention("Hello @al ", tokenStart = 6, username = "alice")

        assertEquals("Hello @alice ", insertion.text)
        assertEquals(13, insertion.cursorPos)
    }

    @Test
    fun `insertMention does not add a space before punctuation`() {
        val insertion = insertMention("Hello @al, rest", tokenStart = 6, username = "alice")

        assertEquals("Hello @alice, rest", insertion.text)
        assertEquals(12, insertion.cursorPos)
        assertEquals(9, insertion.replacedEnd)
    }

    @Test
    fun `insertMention replaces the whole token when the caret sits inside it`() {
        // The text is the same as if the caret were between "a" and "l" in "Hello @al".
        val insertion = insertMention("Hello @al", tokenStart = 6, username = "alice")

        assertEquals("Hello @alice ", insertion.text)
    }
}
