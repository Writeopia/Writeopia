package io.writeopia.sdk.network.oauth

import io.ktor.client.plugins.auth.providers.BearerTokens
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The bearer tokens the client keeps between requests, in place of Ktor's own cache.
 *
 * Ktor's cache can't be emptied while a refresh holds its lock: its `clearToken` only schedules
 * the clear, and requests read the cached token without the lock, so a request sent after a
 * sign-out could still carry the previous account's token. Here [clear] takes effect before it
 * returns, a load that a clear overtook is redone, and a refresh that a clear overtook is not
 * kept (nor used to retry the refused request, which was the previous account's). Each [clear]
 * starts a new generation; a token is only stored for the generation its read started in.
 *
 * The lock is never held while [load] runs (reading tokens can be slow: the desktop decrypts
 * them).
 */
internal class BearerTokenCache(
    private val load: suspend () -> BearerTokens?,
) {

    private val mutex = Mutex()
    private var generation = 0L
    private var tokens: BearerTokens? = null

    /** The cached tokens, else the stored ones, read again if a [clear] came during the read. */
    suspend fun get(): BearerTokens? {
        repeat(MAX_READS) {
            val readStartedIn = mutex.withLock {
                tokens?.let { return it }
                generation
            }

            val loaded = load()

            mutex.withLock {
                if (generation == readStartedIn) {
                    tokens = loaded
                    return loaded
                }
            }
        }

        // The tokens kept changing hands while being read: send this read, keep nothing.
        return load()
    }

    /** The generation now, to give to [store] once a refresh is done. */
    suspend fun generation(): Long = mutex.withLock { generation }

    /**
     * Keeps refreshed [tokens] unless a [clear] came since [startedIn]: they would then belong to
     * the account that was signed in before. Returns whether they were kept.
     */
    suspend fun store(tokens: BearerTokens, startedIn: Long): Boolean =
        mutex.withLock {
            (generation == startedIn).also { current -> if (current) this.tokens = tokens }
        }

    /** Forgets the tokens: no request that starts after this returns sends them. */
    suspend fun clear() {
        mutex.withLock {
            generation++
            tokens = null
        }
    }

    private companion object {
        const val MAX_READS = 3
    }
}
