package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.SNAPSHOT_COALESCE_WINDOW_MS
import com.browntowndev.enclave.domain.model.chat.isTerminalSnapshot
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coalesces live (non-terminal) snapshots to at most one emission per
 * [windowMs]: the first value emits immediately, later values in the
 * window collapse to the latest, which emits when the window closes
 * and opens the next window. A terminal snapshot flushes immediately
 * and drops any pending live value, so turn completion never waits
 * for the window. Publishes are whole-value replaces, so dropped
 * intermediates lose no state.
 *
 * Edge semantics differ per pipeline stage by design: this stage is
 * leading-plus-trailing; `TurnSession` publishing is drop-inside-window
 * (with a structural bypass). The shared window itself lives in
 * [SNAPSHOT_COALESCE_WINDOW_MS].
 */
internal fun Flow<AccumulatedMessages?>.throttleNonTerminalSnapshotEmissions(
    windowMs: Long = SNAPSHOT_COALESCE_WINDOW_MS,
): Flow<AccumulatedMessages?> = channelFlow {
    val upstream = Channel<AccumulatedMessages?>(Channel.CONFLATED)
    launch {
        try {
            collect { snapshot -> upstream.send(snapshot) }
        } finally {
            upstream.close()
        }
    }
    for (first in upstream) {
        send(first)
        if (!first.isTerminalSnapshot()) {
            var windowOpen = true
            while (windowOpen) {
                windowOpen =
                    drainSnapshotWindow(upstream, windowMs) { snapshot -> send(snapshot) } ==
                        ThrottleWindowOutcome.TrailingEmitted
            }
        }
    }
}

private enum class ThrottleWindowOutcome {
    /** Window expired with a pending value: trailing value emitted, next window opens. */
    TrailingEmitted,

    /** Window expired with nothing pending: back to leading-edge receives. */
    WindowExpired,

    /** A terminal value flushed immediately, dropping any pending live value. */
    TerminalEmitted,

    /** Upstream closed: pending value (if any) flushed, throttle ends. */
    Closed,
}

/**
 * Collects one coalescing window from [upstream], emitting inline: the
 * latest pending live value on timeout (trailing edge), a terminal value
 * the moment it arrives, or the pending value when upstream closes.
 */
private suspend fun drainSnapshotWindow(
    upstream: Channel<AccumulatedMessages?>,
    windowMs: Long,
    emit: suspend (AccumulatedMessages?) -> Unit,
): ThrottleWindowOutcome {
    var pending: AccumulatedMessages? = null
    var hasPending = false
    var terminal: AccumulatedMessages? = null
    // True when the loop below ended because upstream closed; null on timeout.
    val upstreamClosed =
        withTimeoutOrNull(windowMs) {
            for (next in upstream) {
                if (next.isTerminalSnapshot()) {
                    terminal = next
                    break
                }
                pending = next
                hasPending = true
            }
            true
        }
    return when {
        terminal != null -> {
            emit(terminal)
            ThrottleWindowOutcome.TerminalEmitted
        }
        upstreamClosed != null -> {
            if (hasPending) emit(pending)
            ThrottleWindowOutcome.Closed
        }
        hasPending -> {
            emit(pending)
            ThrottleWindowOutcome.TrailingEmitted
        }
        else -> ThrottleWindowOutcome.WindowExpired
    }
}
