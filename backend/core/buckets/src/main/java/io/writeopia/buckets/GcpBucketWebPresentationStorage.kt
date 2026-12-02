package io.writeopia.buckets

import com.google.cloud.storage.BlobId
import com.google.cloud.storage.BlobInfo
import com.google.cloud.storage.Storage
import io.writeopia.backend.models.WebPresentationStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The presentations written as web pages, in a public bucket of their own:
 * `presentations/<workspaceId>/<presentationId>/index.html`, served at
 * [BucketConfig.presentationsBaseUrl] (slides.writeopia.io, sandboxed by the load balancer), never
 * under writeopia.io itself, so the script of a page can't act with the sessions of its visitors.
 *
 * A presentation published again keeps its object name, so its link stays the same: the cache
 * is short, so the new version shows within a minute.
 */
object GcpBucketWebPresentationStorage : WebPresentationStorage {

    private const val FOLDER = "presentations"

    private const val CACHE_CONTROL = "public, max-age=60"

    private val storage by lazy { GcpStorageProvider.storage }

    override suspend fun store(workspaceId: String, presentationId: String, html: ByteArray): String =
        withContext(Dispatchers.IO) {
            val objectName = objectName(workspaceId, presentationId)
            val blobInfo = BlobInfo.newBuilder(BucketConfig.presentationsBucketName(), objectName)
                .setContentType("text/html; charset=utf-8")
                .setCacheControl(CACHE_CONTROL)
                .build()

            storage.create(blobInfo, html)

            "${BucketConfig.presentationsBaseUrl().trimEnd('/')}/$objectName"
        }

    override suspend fun delete(workspaceId: String, presentationId: String) {
        withContext(Dispatchers.IO) {
            storage.delete(BlobId.of(BucketConfig.presentationsBucketName(), objectName(workspaceId, presentationId)))
        }
    }

    override suspend fun read(workspaceId: String, presentationId: String): ByteArray? =
        withContext(Dispatchers.IO) {
            storage.get(BlobId.of(BucketConfig.presentationsBucketName(), objectName(workspaceId, presentationId)))
                ?.getContent()
        }

    override suspend fun deleteWorkspace(workspaceId: String) {
        withContext(Dispatchers.IO) {
            storage.list(BucketConfig.presentationsBucketName(), Storage.BlobListOption.prefix("$FOLDER/$workspaceId/"))
                .iterateAll()
                .forEach { blob -> blob.delete() }
        }
    }

    fun objectName(workspaceId: String, presentationId: String) = "$FOLDER/$workspaceId/$presentationId/index.html"
}
