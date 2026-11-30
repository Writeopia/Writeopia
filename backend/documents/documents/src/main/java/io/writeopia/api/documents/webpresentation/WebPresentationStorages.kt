package io.writeopia.api.documents.webpresentation

import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.buckets.GcpBucketWebPresentationStorage

object WebPresentationStorages {
    /** One for the whole process in debug mode, so every route sees the same pages. */
    private val debugStorage by lazy { DebugWebPresentationStorage() }

    /** The public bucket, or the pages in memory in debug mode. */
    fun of(debugMode: Boolean): WebPresentationStorage =
        if (debugMode) debugStorage else GcpBucketWebPresentationStorage
}
