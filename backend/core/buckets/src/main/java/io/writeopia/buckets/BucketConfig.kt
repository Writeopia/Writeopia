package io.writeopia.buckets

import com.google.cloud.storage.Storage
import com.google.cloud.storage.StorageOptions

object GcpStorageProvider {
    /**
     * STORAGE_EMULATOR_HOST (e.g. http://localhost:4443, fake-gcs-server) points the client at
     * a local emulator: the Java client doesn't read it on its own. Never set on Cloud Run.
     * The credentials stay the default ones, so signed URLs are still signed.
     */
    val storage: Storage by lazy {
        val emulatorHost = System.getenv("STORAGE_EMULATOR_HOST")
        if (emulatorHost.isNullOrBlank()) {
            StorageOptions.getDefaultInstance().service
        } else {
            StorageOptions.newBuilder().setHost(emulatorHost).build().service
        }
    }
}

object BucketConfig {

    fun imagesBucketName(debugMode: Boolean): String =
        if (debugMode) {
            ""
        } else {
            System.getenv("IMAGES_BUCKET_NAME")
                ?: throw IllegalStateException(
                    "Environment variable 'IMAGES_BUCKET_NAME' is not set."
                )
        }

    fun bucketBaseUrl(debugMode: Boolean): String =
        if (debugMode) {
            ""
        } else {
            System.getenv("BUCKET_BASE_NAME")
                ?: throw IllegalStateException(
                    "Environment variable 'BUCKET_BASE_NAME' is not set."
                )
        }

    /** The public bucket of the header pictures, behind the CDN. */
    fun headerImagesBucketName(debugMode: Boolean): String =
        if (debugMode) {
            ""
        } else {
            System.getenv("HEADER_IMAGES_BUCKET_NAME")
                ?: throw IllegalStateException(
                    "Environment variable 'HEADER_IMAGES_BUCKET_NAME' is not set."
                )
        }

    /** The private bucket with the page of every presentation, published or not. */
    fun privatePresentationsBucketName(): String =
        System.getenv("PRESENTATIONS_PRIVATE_BUCKET_NAME")
            ?: throw IllegalStateException("Environment variable 'PRESENTATIONS_PRIVATE_BUCKET_NAME' is not set.")

    /** The public bucket, with a copy of the page of each published presentation. */
    fun presentationsBucketName(): String =
        System.getenv("PRESENTATIONS_BUCKET_NAME")
            ?: throw IllegalStateException("Environment variable 'PRESENTATIONS_BUCKET_NAME' is not set.")

    /**
     * Where the pages of the presentations are served from: https://slides.writeopia.io in
     * production (PRESENTATIONS_BASE_URL; the load balancer serves the bucket there in a CSP
     * sandbox, since the pages run their own scripts), else the bucket on storage.googleapis.com.
     */
    fun presentationsBaseUrl(): String =
        System.getenv("PRESENTATIONS_BASE_URL")?.takeIf { it.isNotBlank() }
            ?: "https://storage.googleapis.com/${presentationsBucketName()}"

    /** The host the CDN serves the header pictures from, like https://writeopia.io */
    fun headerImagesBaseUrl(debugMode: Boolean): String =
        if (debugMode) {
            ""
        } else {
            System.getenv("HEADER_IMAGES_BASE_URL")
                ?: throw IllegalStateException(
                    "Environment variable 'HEADER_IMAGES_BASE_URL' is not set."
                )
        }
}
