package io.writeopia.api.core.server

import org.slf4j.LoggerFactory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoggingTest {

    @Test
    fun `the connection pool no longer logs at debug`() {
        val pool = LoggerFactory.getLogger("com.zaxxer.hikari.pool.HikariPool")
        assertTrue(pool.isDebugEnabled, "logback logs DEBUG without a configuration")

        logAtInfo()

        assertFalse(pool.isDebugEnabled)
        assertTrue(pool.isInfoEnabled)
    }
}
