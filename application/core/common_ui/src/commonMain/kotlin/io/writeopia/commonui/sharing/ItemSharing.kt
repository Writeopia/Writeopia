package io.writeopia.commonui.sharing

import io.writeopia.sdk.models.utils.ResultData

/** Who may open an item (a presentation, later a document). */
data class ItemAccess(
    /** Anyone with the link, or only its workspace and [people]. */
    val isPublic: Boolean,
    /** What "Copy link" copies: opens the item for whoever may open it. */
    val link: String,
    /** The people outside the workspace it is shared with, who can only view it. */
    val people: List<Person>,
) {
    data class Person(val id: String, val email: String)
}

/** Reads and changes who may open one item. Each call answers the access as it is afterwards. */
interface ItemSharing {
    suspend fun access(): ResultData<ItemAccess>

    /** Shares the item with the person of [email], who gets an invitation. */
    suspend fun share(email: String): ResultData<ItemAccess>

    suspend fun remove(personId: String): ResultData<ItemAccess>

    suspend fun setPublic(isPublic: Boolean): ResultData<ItemAccess>
}
