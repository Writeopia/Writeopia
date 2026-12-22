package io.writeopia.sdk.serialization.data

import kotlinx.serialization.Serializable

/**
 * Every text of a presentation made by the cloud AI, slide by slide, in order. The page keeps
 * exactly this JSON in `<script type="application/json" id="writeopia-content">` and draws each
 * text into the elements marked `data-wr="<slide id>.<field key>"`, so editing the texts only
 * replaces that block: the design, layout and animations of the page never change.
 */
@Serializable
data class WebPresentationContentApi(
    val slides: List<WebPresentationSlideApi> = emptyList(),
)

/** One slide (or card, scene…): [id] like `s1`, its texts in the order they show. */
@Serializable
data class WebPresentationSlideApi(
    val id: String,
    val fields: List<WebPresentationFieldApi> = emptyList(),
)

/** One text of a slide: [key] like `title` or `point1`, unique within its slide. */
@Serializable
data class WebPresentationFieldApi(
    val key: String,
    val text: String,
)
