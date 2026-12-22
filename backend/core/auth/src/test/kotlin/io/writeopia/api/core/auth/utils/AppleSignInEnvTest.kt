package io.writeopia.api.core.auth.utils

import kotlin.test.Test
import kotlin.test.assertEquals

class AppleSignInEnvTest {

    private val webRedirect = "https://app.writeopia.io/auth/login"
    private val appRedirect = "https://writeopia.io/api/auth/login/apple/callback"

    @Test
    fun `each Services ID gets its own redirect`() {
        assertEquals(
            mapOf("io.writeopia.web" to webRedirect, "io.writeopia.apps" to appRedirect),
            AppleSignInEnv.redirectUris("io.writeopia.web", webRedirect, "io.writeopia.apps", appRedirect),
        )
    }

    @Test
    fun `a Services ID without its redirect is left out`() {
        assertEquals(
            mapOf("io.writeopia.apps" to appRedirect),
            AppleSignInEnv.redirectUris("io.writeopia.web", null, "io.writeopia.apps", appRedirect),
        )
        assertEquals(
            mapOf("io.writeopia.web" to webRedirect),
            AppleSignInEnv.redirectUris("io.writeopia.web", webRedirect, "io.writeopia.apps", null),
        )
        assertEquals(emptyMap(), AppleSignInEnv.redirectUris(null, webRedirect, null, appRedirect))
    }
}
