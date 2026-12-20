package io.writeopia.auth.apple

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AppleAuthorizationTest {

    private val authorization = AppleAuthorization(
        target = AppleAuthorization.ANDROID_TARGET,
        random = "AbCdEfGhIjKlMnOp",
        nonce = "raw",
        hashedNonce = "hash",
    )

    @Test
    fun `the answer of this attempt is told by its state`() {
        assertEquals("a.AbCdEfGhIjKlMnOp", authorization.state)
        assertTrue(authorization.isAnswer("state=a.AbCdEfGhIjKlMnOp&code=c&id_token=t"))
        assertFalse(authorization.isAnswer("state=a.other&code=c&id_token=t"))
        assertFalse(authorization.isAnswer(""))
        assertFalse(authorization.isAnswer(null))
    }

    @Test
    fun `a query that can't be decoded is no answer and no crash`() {
        // Any app can send this link to the exported activity while a sign-in waits.
        assertFalse(authorization.isAnswer("state=%GG"))
        assertFalse(authorization.isAnswer("state=a.AbCdEfGhIjKlMnOp&code=%"))
        assertIs<AppleSignInResult.Failure>(authorization.result("state=%GG"))
    }

    @Test
    fun `the result carries the raw nonce and the relayed fields`() {
        val success = assertIs<AppleSignInResult.Success>(
            authorization.result("state=a.AbCdEfGhIjKlMnOp&code=c&id_token=t&name=Ana+Silva")
        )
        assertEquals(AppleCredential("t", "c", "raw", "Ana Silva"), success.credential)
    }
}
