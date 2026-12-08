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
}
