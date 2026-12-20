package io.writeopia.api.core.auth.utils

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountAllowlistTest {

    @Test
    fun `outside staging everyone is allowed, whatever the list`() {
        val allowlist = AccountAllowlist.fromEnv(stagingMode = false, raw = "ana@writeopia.io")

        assertTrue(allowlist.isOpen)
        assertTrue(allowlist.allows("anyone@example.com"))
    }

    @Test
    fun `staging without a list allows only the default domains`() {
        for (raw in listOf(null, "", " , ")) {
            val allowlist = AccountAllowlist.fromEnv(stagingMode = true, raw = raw)

            assertFalse(allowlist.isOpen)
            assertTrue(allowlist.allows("ana@writeopia.io"))
            assertTrue(allowlist.allows("ana@writeopia.com.br"))
            assertFalse(allowlist.allows("ana@gmail.com"))
        }
    }

    @Test
    fun `entries match a whole address or a whole domain, ignoring case and spaces`() {
        val allowlist = AccountAllowlist.fromEnv(stagingMode = true, raw = " Ana@Gmail.com , @Writeopia.io ")

        assertTrue(allowlist.allows("ana@gmail.com"))
        assertTrue(allowlist.allows(" ANA@GMAIL.COM "))
        assertTrue(allowlist.allows("bia@writeopia.io"))
        assertFalse(allowlist.allows("bia@gmail.com"))
        assertFalse(allowlist.allows("ana@gmail.com.evil.io"))
    }

    @Test
    fun `a domain entry matches neither subdomains nor look-alike domains`() {
        val allowlist = AccountAllowlist.of(listOf("@writeopia.io"))

        assertFalse(allowlist.allows("ana@mail.writeopia.io"))
        assertFalse(allowlist.allows("ana@notwriteopia.io"))
        assertFalse(allowlist.allows("ana@writeopia.io.evil.com"))
    }

    @Test
    fun `malformed addresses are refused`() {
        val allowlist = AccountAllowlist.of(listOf("@writeopia.io"))

        assertFalse(allowlist.allows("writeopia.io"))
        assertFalse(allowlist.allows("@writeopia.io"))
        assertFalse(allowlist.allows("a@b@writeopia.io"))
    }
}
