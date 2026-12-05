package app.resonance.data.songdetails

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Enforces MusicBrainz's 1 request/second etiquette across callers.
 */
class MusicBrainzRateLimiter(
    private val minIntervalMs: Long = 1_050L,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val delayMs: suspend (Long) -> Unit = { delay(it) }
) {
    private val mutex = Mutex()
    private var nextAllowedAtMs = 0L

    suspend fun acquire() {
        mutex.withLock {
            val now = nowMs()
            val waitMs = (nextAllowedAtMs - now).coerceAtLeast(0L)
            if (waitMs > 0L) {
                delayMs(waitMs)
            }
            nextAllowedAtMs = maxOf(now, nextAllowedAtMs) + minIntervalMs
        }
    }
}
