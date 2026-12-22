package io.writeopia.buckets

import com.google.cloud.storage.BlobId
import com.google.cloud.storage.BlobInfo
import com.google.cloud.storage.Storage
import io.writeopia.backend.models.WebPresentationStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * The presentations written as web pages, as `presentations/<workspaceId>/<presentationId>/index.html`
 * in two buckets: a private one with every page, and a public one with a copy of the published
 * ones, served at [BucketConfig.presentationsBaseUrl] (slides.writeopia.io, sandboxed by the load
 * balancer), never under writeopia.io itself, so the script of a page can't act with the sessions
 * of its visitors. A private page opens with a signed link on storage.googleapis.com, another
 * site altogether.
 *
 * The object name never changes, so the public link stays the same: the cache is short, so a new
 * version shows, and an unpublished page goes, within a minute.
 */
object GcpBucketWebPresentationStorage : WebPresentationStorage {

    private const val FOLDER = "presentations"

    private const val PUBLIC_CACHE_CONTROL = "public, max-age=60"

    private const val PRIVATE_CACHE_CONTROL = "private, no-store"

    /** Long enough to give a talk and reload the page. */
    private const val TEMPORARY_URL_MINUTES = 60L

    private val storage by lazy { GcpStorageProvider.storage }

    override suspend fun store(workspaceId: String, presentationId: String, html: ByteArray) =
        write(BucketConfig.privatePresentationsBucketName(), workspaceId, presentationId, html, PRIVATE_CACHE_CONTROL)

    override suspend fun publish(workspaceId: String, presentationId: String, html: ByteArray) =
        write(BucketConfig.presentationsBucketName(), workspaceId, presentationId, html, PUBLIC_CACHE_CONTROL)

    override suspend fun unpublish(workspaceId: String, presentationId: String) {
        withContext(Dispatchers.IO) {
            storage.delete(BlobId.of(BucketConfig.presentationsBucketName(), objectName(workspaceId, presentationId)))
        }
    }

    override fun publicUrl(workspaceId: String, presentationId: String): String =
        "${BucketConfig.presentationsBaseUrl().trimEnd('/')}/${objectName(workspaceId, presentationId)}"

    override suspend fun temporaryUrl(workspaceId: String, presentationId: String): String =
        withContext(Dispatchers.IO) {
            val blobId = BlobId.of(BucketConfig.privatePresentationsBucketName(), objectName(workspaceId, presentationId))
            storage.signUrl(
                BlobInfo.newBuilder(blobId).build(),
                TEMPORARY_URL_MINUTES,
                TimeUnit.MINUTES,
                Storage.SignUrlOption.withV4Signature(),
            ).toString()
        }

    override suspend fun delete(workspaceId: String, presentationId: String) {
        // The public copy first: a failure after it never leaves a page public.
        unpublish(workspaceId, presentationId)
        withContext(Dispatchers.IO) {
            storage.delete(BlobId.of(BucketConfig.privatePresentationsBucketName(), objectName(workspaceId, presentationId)))
        }
    }

    override suspend fun read(workspaceId: String, presentationId: String): ByteArray? =
        withContext(Dispatchers.IO) {
            storage.get(BlobId.of(BucketConfig.privatePresentationsBucketName(), objectName(workspaceId, presentationId)))
                ?.getContent()
        }

    override suspend fun deleteWorkspace(workspaceId: String) {
        withContext(Dispatchers.IO) {
            listOf(BucketConfig.presentationsBucketName(), BucketConfig.privatePresentationsBucketName()).forEach { bucket ->
                storage.list(bucket, Storage.BlobListOption.prefix("$FOLDER/$workspaceId/"))
                    .iterateAll()
                    .forEach { blob -> blob.delete() }
            }
        }
    }

    private suspend fun write(
        bucket: String,
        workspaceId: String,
        presentationId: String,
        html: ByteArray,
        cacheControl: String,
    ) {
        withContext(Dispatchers.IO) {
            val blobInfo = BlobInfo.newBuilder(bucket, objectName(workspaceId, presentationId))
                .setContentType("text/html; charset=utf-8")
                .setCacheControl(cacheControl)
                .build()

            storage.create(blobInfo, html)
        }
    }

    fun objectName(workspaceId: String, presentationId: String) = "$FOLDER/$workspaceId/$presentationId/index.html"
}
