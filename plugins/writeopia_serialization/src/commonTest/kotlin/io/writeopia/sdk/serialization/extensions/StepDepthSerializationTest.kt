package io.writeopia.sdk.serialization.extensions

import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.serialization.data.StoryStepApi
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sdk.utils.iterables.Rank
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StepDepthSerializationTest {

    @Test
    fun aStepWithoutDepthIsWrittenAsBefore() {
        val json = writeopiaJson.encodeToString(
            StoryStepApi.serializer(),
            StoryStep(type = StoryTypes.TEXT.type, text = "a").toApi(Rank.at(1))
        )

        assertFalse(json.contains("depth"), json)
    }

    @Test
    fun theDepthGoesAndComesBack() {
        val json = writeopiaJson.encodeToString(
            StoryStepApi.serializer(),
            StoryStep(type = StoryTypes.TEXT.type, text = "a", depth = 2).toApi(Rank.at(1))
        )
        assertTrue(json.contains("\"depth\":2"), json)

        val step = writeopiaJson.decodeFromString(StoryStepApi.serializer(), json).toModel()
        assertEquals(2, step.depth)
    }

    @Test
    fun aMissingDepthIsZeroAndOutOfRangeIsClamped() {
        fun depthOf(extra: String): Int = writeopiaJson.decodeFromString(
            StoryStepApi.serializer(),
            """{"id":"s","type":{"name":"message","number":0},"position":"0001000000"$extra}"""
        ).toModel().depth

        assertEquals(0, depthOf(""))
        assertEquals(StoryStep.MAX_DEPTH, depthOf(""","depth":7"""))
        assertEquals(0, depthOf(""","depth":-3"""))
    }
}
