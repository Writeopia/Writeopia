package io.writeopia.common.utils.env

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.getenv

actual object EnvUtils {
    @OptIn(ExperimentalForeignApi::class)
    actual fun getAdminKey(): String? = getenv("WRITEOPIA_ADMIN_KEY")?.toKString()

    @OptIn(ExperimentalForeignApi::class)
    actual fun getLocalAiUrl(): String? =
        getenv("LOCAL_AI_URL")?.toKString()?.takeIf { it.isNotBlank() }

    // The native targets are iOS, which has no desktop window buttons.
    actual fun isMacOs(): Boolean = false

    actual fun isLinux(): Boolean = false
}
