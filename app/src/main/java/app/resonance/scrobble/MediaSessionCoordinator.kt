package app.resonance.scrobble

internal data class SessionSnapshot(
    val packageName: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long?,
    val playbackState: Int,
    val positionMs: Long,
    val playbackSpeed: Float,
    val lastPositionUpdateElapsedMs: Long,
    val artworkKeyHint: String = ""
) {
    val hasPlayableMetadata: Boolean
        get() = title.isNotBlank() && artist.isNotBlank()

    val trackKey: String
        get() = "$packageName|$artist|$title|$durationMs"
}

internal interface MediaSessionHandle {
    val token: Any
    val packageName: String
    fun currentSnapshot(): SessionSnapshot?
    fun registerCallback(
        onChanged: () -> Unit,
        onDestroyed: () -> Unit
    ): Any
    fun unregisterCallback(registration: Any)
}

internal data class ActivePlayingSession(
    val handle: MediaSessionHandle,
    val snapshot: SessionSnapshot,
    val estimatedPositionMs: Long,
    val watchdogDeadlineElapsedMs: Long?
)

internal data class SessionEvaluation(
    val activePlaying: ActivePlayingSession?,
    val timerState: ScrobbleTimerState
)

/**
 * Tracks all allowed active media sessions, owns their callback registrations so none leak,
 * and chooses the actively playing session on every session, metadata, state, or watchdog event.
 */
internal class MediaSessionCoordinator(
    private val onReevaluated: (SessionEvaluation) -> Unit
) {
    private data class RegisteredSession(
        val handle: MediaSessionHandle,
        val registration: Any
    )

    private data class FallbackAnchor(
        val trackKey: String,
        val positionMs: Long,
        val observedAtElapsedMs: Long
    )

    private data class PlayingCandidate(
        val index: Int,
        val handle: MediaSessionHandle,
        val snapshot: SessionSnapshot,
        val effectiveUpdateElapsedMs: Long,
        val watchdogDeadlineElapsedMs: Long?
    )

    private val registered = linkedMapOf<Any, RegisteredSession>()
    private val fallbackAnchors = mutableMapOf<Any, FallbackAnchor>()
    private var orderedTokens: List<Any> = emptyList()
    private var trackedToken: Any? = null

    fun registeredCallbackCount(): Int = registered.size

    fun hasRegisteredSession(token: Any): Boolean = registered.containsKey(token)

    fun updateSessions(
        handles: List<MediaSessionHandle>,
        isPackageAllowed: (String) -> Boolean,
        nowElapsedMs: Long
    ): SessionEvaluation {
        val allowed = handles.filter { isPackageAllowed(it.packageName) }
        val allowedByToken = LinkedHashMap<Any, MediaSessionHandle>(allowed.size)
        for (handle in allowed) {
            allowedByToken.putIfAbsent(handle.token, handle)
        }

        val removedTokens = registered.keys.filter { it !in allowedByToken }
        var trackedRemoved = false
        for (token in removedTokens) {
            if (token == trackedToken) trackedRemoved = true
            unregisterToken(token)
        }

        for ((token, handle) in allowedByToken) {
            if (!registered.containsKey(token)) {
                val registration = handle.registerCallback(
                    onChanged = { onSessionChanged(token, currentElapsedMsProvider()) },
                    onDestroyed = { onSessionDestroyed(token, currentElapsedMsProvider()) }
                )
                registered[token] = RegisteredSession(handle, registration)
            }
        }

        orderedTokens = allowedByToken.keys.toList()
        return evaluate(nowElapsedMs = nowElapsedMs, trackedRemoved = trackedRemoved)
    }

    var currentElapsedMsProvider: () -> Long = { 0L }

    fun onSessionChanged(token: Any, nowElapsedMs: Long): SessionEvaluation {
        if (!registered.containsKey(token)) {
            return evaluate(nowElapsedMs = nowElapsedMs, trackedRemoved = false)
        }
        return evaluate(
            nowElapsedMs = nowElapsedMs,
            trackedRemoved = false,
            preferredToken = token
        )
    }

    fun onSessionDestroyed(token: Any, nowElapsedMs: Long): SessionEvaluation {
        val trackedRemoved = (token == trackedToken)
        unregisterToken(token)
        orderedTokens = orderedTokens.filterNot { it == token }
        return evaluate(nowElapsedMs = nowElapsedMs, trackedRemoved = trackedRemoved)
    }

    fun evaluate(
        nowElapsedMs: Long,
        trackedRemoved: Boolean = false,
        preferredToken: Any? = null
    ): SessionEvaluation {
        val candidates = mutableListOf<PlayingCandidate>()

        orderedTokens.forEachIndexed { index, token ->
            val entry = registered[token] ?: return@forEachIndexed
            val snapshot = entry.handle.currentSnapshot() ?: return@forEachIndexed
            if (!snapshot.hasPlayableMetadata) return@forEachIndexed

            val disposition = PlaybackStateMapper.map(snapshot.playbackState)
            if (!disposition.showNowPlaying) {
                fallbackAnchors.remove(token)
                return@forEachIndexed
            }

            val effectiveUpdateElapsedMs = resolveEffectiveUpdateElapsedMs(token, snapshot, nowElapsedMs)
            val quirk = MediaPlayerQuirks.forPackage(snapshot.packageName)
            val graceMs = quirk?.watchdogGraceMs ?: PlaybackWatchdog.DEFAULT_GRACE_MS
            val deadline = if (quirk?.disableWatchdog == true) {
                null
            } else {
                PlaybackWatchdog.estimateEndElapsedMs(
                    positionMs = snapshot.positionMs,
                    playbackSpeed = snapshot.playbackSpeed,
                    lastPositionUpdateElapsedMs = effectiveUpdateElapsedMs,
                    durationMs = snapshot.durationMs,
                    fallbackNowElapsedMs = effectiveUpdateElapsedMs,
                    graceMs = graceMs
                )
            }

            if (deadline != null && nowElapsedMs >= deadline) {
                return@forEachIndexed
            }

            candidates += PlayingCandidate(
                index = index,
                handle = entry.handle,
                snapshot = snapshot,
                effectiveUpdateElapsedMs = effectiveUpdateElapsedMs,
                watchdogDeadlineElapsedMs = deadline
            )
        }

        val winner = chooseWinner(candidates, preferredToken)
        val evaluation = if (winner != null) {
            trackedToken = winner.handle.token
            val position = PlaybackWatchdog.estimatedPositionMs(
                playbackState = winner.snapshot.playbackState,
                positionMs = winner.snapshot.positionMs,
                playbackSpeed = winner.snapshot.playbackSpeed,
                lastPositionUpdateElapsedMs = winner.effectiveUpdateElapsedMs,
                nowElapsedMs = nowElapsedMs
            )
            SessionEvaluation(
                activePlaying = ActivePlayingSession(
                    handle = winner.handle,
                    snapshot = winner.snapshot,
                    estimatedPositionMs = position,
                    watchdogDeadlineElapsedMs = winner.watchdogDeadlineElapsedMs
                ),
                timerState = ScrobbleTimerState.RUNNING
            )
        } else {
            val timerState = resolveNonPlayingTimerState(nowElapsedMs, trackedRemoved)
            if (timerState == ScrobbleTimerState.STOPPED) {
                trackedToken = null
            }
            SessionEvaluation(
                activePlaying = null,
                timerState = timerState
            )
        }

        onReevaluated(evaluation)
        return evaluation
    }

    fun disconnect(): SessionEvaluation {
        val tokens = registered.keys.toList()
        for (token in tokens) {
            unregisterToken(token)
        }
        orderedTokens = emptyList()
        fallbackAnchors.clear()
        trackedToken = null
        val evaluation = SessionEvaluation(
            activePlaying = null,
            timerState = ScrobbleTimerState.STOPPED
        )
        onReevaluated(evaluation)
        return evaluation
    }

    private fun chooseWinner(
        candidates: List<PlayingCandidate>,
        preferredToken: Any?
    ): PlayingCandidate? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        return candidates.maxWithOrNull(
            compareBy<PlayingCandidate> { it.effectiveUpdateElapsedMs }
                .thenBy { if (it.handle.token == preferredToken) 1 else 0 }
                .thenByDescending { it.index }
        )
    }

    private fun resolveNonPlayingTimerState(
        nowElapsedMs: Long,
        trackedRemoved: Boolean
    ): ScrobbleTimerState {
        if (trackedRemoved) return ScrobbleTimerState.STOPPED
        val currentToken = trackedToken ?: return ScrobbleTimerState.STOPPED
        val entry = registered[currentToken] ?: return ScrobbleTimerState.STOPPED
        val snapshot = entry.handle.currentSnapshot() ?: return ScrobbleTimerState.STOPPED
        val disposition = PlaybackStateMapper.map(snapshot.playbackState)
        if (disposition.showNowPlaying) {
            // Only reachable when the session is still STATE_PLAYING but expired by watchdog.
            val quirk = MediaPlayerQuirks.forPackage(snapshot.packageName)
            val graceMs = quirk?.watchdogGraceMs ?: PlaybackWatchdog.DEFAULT_GRACE_MS
            val effectiveUpdate = resolveEffectiveUpdateElapsedMs(currentToken, snapshot, nowElapsedMs)
            val expired = quirk?.disableWatchdog != true && PlaybackWatchdog.isExpired(
                playbackState = snapshot.playbackState,
                positionMs = snapshot.positionMs,
                playbackSpeed = snapshot.playbackSpeed,
                lastPositionUpdateElapsedMs = effectiveUpdate,
                durationMs = snapshot.durationMs,
                nowElapsedMs = nowElapsedMs,
                graceMs = graceMs
            )
            return if (expired) ScrobbleTimerState.STOPPED else ScrobbleTimerState.RUNNING
        }
        return disposition.timerState
    }

    private fun resolveEffectiveUpdateElapsedMs(
        token: Any,
        snapshot: SessionSnapshot,
        nowElapsedMs: Long
    ): Long {
        if (snapshot.lastPositionUpdateElapsedMs > 0L) {
            fallbackAnchors.remove(token)
            return snapshot.lastPositionUpdateElapsedMs
        }
        val existing = fallbackAnchors[token]
        if (existing != null &&
            existing.trackKey == snapshot.trackKey &&
            existing.positionMs == snapshot.positionMs
        ) {
            return existing.observedAtElapsedMs
        }
        val anchor = FallbackAnchor(snapshot.trackKey, snapshot.positionMs, nowElapsedMs)
        fallbackAnchors[token] = anchor
        return nowElapsedMs
    }

    private fun unregisterToken(token: Any) {
        val removed = registered.remove(token)
        fallbackAnchors.remove(token)
        if (removed != null) {
            runCatching { removed.handle.unregisterCallback(removed.registration) }
        }
    }
}
