package io.writeopia.sdk.model.story

import io.writeopia.sdk.models.story.StoryTypes
import kotlin.test.Test
import kotlin.test.assertEquals

class StoryTypesTest {

    @Test
    fun everyTypeIsFoundByItsNumber() {
        StoryTypes.entries.forEach { type ->
            assertEquals(type, StoryTypes.fromNumber(type.type.number))
        }
    }

    @Test
    fun aNumberNoTypeHasReadsAsText() {
        // 12 to 15 were the headings, removed long ago; 9999 was never a type.
        listOf(12, 13, 14, 15, 9999, -1).forEach { number ->
            assertEquals(StoryTypes.TEXT, StoryTypes.fromNumber(number))
        }
    }
}
