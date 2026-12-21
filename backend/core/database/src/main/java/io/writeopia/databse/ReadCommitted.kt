package io.writeopia.databse

import app.cash.sqldelight.TransactionWithReturn
import io.writeopia.sql.WriteopiaDbBackend

/**
 * Runs [body] in one transaction of [this] at READ COMMITTED instead of the pool's REPEATABLE
 * READ, for transactions that take a row lock and then decide from what they read after it.
 *
 * At REPEATABLE READ the snapshot is taken by the transaction's first statement, the lock
 * itself, before it waits: a transaction that waited for another one still reads the rows as
 * they were before that one committed (two admins demoting each other would each count the other
 * as still an admin, and both commit). At READ COMMITTED every statement after the lock sees
 * what was committed before it.
 *
 * The SQLDelight dialect can't express `SET TRANSACTION`, so it goes through the driver, which
 * runs it on the connection of the transaction open on this thread. Every [WriteopiaDbBackend]
 * is made on [HikariCp]'s driver; it must be the first statement of the transaction.
 */
fun <R> WriteopiaDbBackend.transactionReadCommitted(body: TransactionWithReturn<R>.() -> R): R =
    transactionWithResult {
        HikariCp.driver().execute(null, "SET TRANSACTION ISOLATION LEVEL READ COMMITTED", 0)
        body()
    }
