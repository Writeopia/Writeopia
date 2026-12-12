package io.writeopia.auth.google

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserCancellationTest {

    // Messages as Credential Manager reported them on a Pixel 9a (Play services 26.48).
    @Test
    fun closingTheGoogleSheetIsACancellation() {
        assertTrue(isUserCancellation("[16] Cancelled by user."))
    }

    @Test
    fun theOlderPlayServicesMessageIsACancellation() {
        assertTrue(isUserCancellation("activity is cancelled by the user."))
    }

    @Test
    fun noMessageIsACancellation() {
        assertTrue(isUserCancellation(null))
        assertTrue(isUserCancellation(""))
    }

    @Test
    fun anUnregisteredAppIsNotACancellation() {
        assertFalse(isUserCancellation("[16] Account reauth failed."))
    }
}
