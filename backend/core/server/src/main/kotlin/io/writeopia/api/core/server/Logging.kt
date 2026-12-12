package io.writeopia.api.core.server

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import org.slf4j.LoggerFactory

/**
 * Logs at INFO and above. Without a configuration logback logs everything at DEBUG (the
 * connection pool every 30 s). Set in code, not in a logback.xml: the native images (auth,
 * media) can't read that file without reflection entries for each of its classes.
 */
fun logAtInfo() {
    (LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as? Logger)?.level = Level.INFO
}
