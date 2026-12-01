package io.writeopia.sdk.serialization.request

import io.writeopia.sdk.serialization.data.WebPresentationFieldApi
import kotlinx.serialization.Serializable

/**
 * Every change the person made on the edit screen, sent at once with "Update"
 * (`POST .../web-presentation/{id}/slides`): [slides] is the presentation as it should end up,
 * in order. A slide of the presentation keeps its [EditedSlideApi.id] and all its fields (texts
 * maybe changed); a new slide has no id and says how it should look in its
 * [EditedSlideApi.instruction]; a slide left out is removed. The slides kept stay in their order.
 *
 * The cloud AI rewrites the page, since only it knows how the page lays out its slides; the backend
 * then checks that the page has exactly these slides and texts.
 */
@Serializable
data class EditWebPresentationSlidesRequest(
    val slides: List<EditedSlideApi>,
)

/** A slide kept ([id] and its [fields]) or a new one (no [id]; [instruction], blank: the AI chooses). */
@Serializable
data class EditedSlideApi(
    val id: String? = null,
    val fields: List<WebPresentationFieldApi> = emptyList(),
    val instruction: String? = null,
)
