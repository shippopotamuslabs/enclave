package com.browntowndev.enclave.core.infrastructure.inference.speech

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import okhttp3.WebSocket
import okio.ByteString
import java.util.concurrent.atomic.AtomicBoolean

/**
 * State machine for one relay STT socket session (ENC-1166): queues
 * PCM until the relay's `ready` frame (capped at the relay's
 * pending-audio bound, mirroring `relay/src/session.ts`), flushes in
 * order, queues `finish` behind the flush when capture ended early,
 * and settles exactly once — the first of final / error / socket
 * failure / close / caller cancel wins, later frames are dropped.
 * [emit] forwards events to the collecting flow; [closeFlow]
 * completes it. Tokens, transcripts, and audio are never logged —
 * only typed failure codes and failure messages.
 */
// ENC-943 (TooManyFunctions, 12 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
internal class RelaySession(
    private val loggingPort: LoggingPort,
    private val emit: (StreamingSttEvent) -> Unit,
    private val closeFlow: () -> Unit,
) {
    private val lock = Any()
    private var socket: WebSocket? = null
    private var ready = false
    private var finishRequested = false
    private var pendingBytes = 0
    private val pending = ArrayDeque<ByteString>()
    private val settled = AtomicBoolean(false)

    val isSettled: Boolean
        get() = settled.get()

    fun attach(webSocket: WebSocket) {
        synchronized(lock) {
            if (socket == null) socket = webSocket
        }
    }

    fun onOpen(
        webSocket: WebSocket,
        startFrame: String,
    ) {
        attach(webSocket)
        webSocket.send(startFrame)
    }

    fun onReadyFrame(webSocket: WebSocket) {
        synchronized(lock) {
            ready = true
            while (pending.isNotEmpty()) {
                webSocket.send(pending.removeFirst())
            }
            pendingBytes = 0
            if (finishRequested) {
                webSocket.send(RelaySttProtocol.FINISH_FRAME)
            }
        }
        emit(StreamingSttEvent.Ready)
    }

    fun onPartial(text: String) {
        emit(StreamingSttEvent.Partial(text))
    }

    fun onFinal(text: String) {
        if (settled.compareAndSet(false, true)) {
            emit(StreamingSttEvent.Final(text))
            closeFlow()
        }
    }

    fun onErrorFrame(failure: StreamingSttFailure) = fail(failure)

    fun onFailure(t: Throwable) {
        loggingPort.warning(TAG, "Relay STT socket failure: ${t.message}")
        fail(StreamingSttFailure.NETWORK_ERROR)
    }

    fun onClosed() {
        if (!settled.get()) fail(StreamingSttFailure.NETWORK_ERROR)
    }

    /** Queues or sends one encoded PCM chunk; overflow fails the session. */
    fun offerAudio(bytes: ByteString) {
        var overflow = false
        synchronized(lock) {
            when {
                settled.get() -> Unit
                ready -> socket?.send(bytes)
                pendingBytes + bytes.size > RelaySttProtocol.MAX_PENDING_AUDIO_BYTES -> overflow = true
                else -> {
                    pending.addLast(bytes)
                    pendingBytes += bytes.size
                }
            }
        }
        if (overflow) fail(StreamingSttFailure.PROTOCOL)
    }

    /** Capture ended: finish now if ready, else right after the ready flush. */
    fun finish() {
        synchronized(lock) {
            if (!settled.get()) {
                if (ready) {
                    socket?.send(RelaySttProtocol.FINISH_FRAME)
                } else {
                    finishRequested = true
                }
            }
        }
    }

    fun fail(failure: StreamingSttFailure) {
        if (settled.compareAndSet(false, true)) {
            loggingPort.warning(TAG, "Relay STT session failed failure=$failure")
            emit(StreamingSttEvent.Failed(failure))
            closeFlow()
        }
    }

    /** Cancellation teardown: polite cancel frame (protocol.ts), then disconnect. */
    fun cancelAndClose() {
        if (settled.compareAndSet(false, true)) {
            try {
                synchronized(lock) { socket }?.send(RelaySttProtocol.CANCEL_FRAME)
            } catch (e: Exception) {
                loggingPort.warning(TAG, "Relay STT cancel send failed: ${e.message}")
            }
        }
        val toClose = synchronized(lock) { socket }
        try {
            toClose?.close(CLOSE_NORMAL, "client closed")
        } catch (e: Exception) {
            loggingPort.warning(TAG, "Relay STT socket close failed: ${e.message}")
        }
        try {
            toClose?.cancel()
        } catch (e: Exception) {
            loggingPort.warning(TAG, "Relay STT socket cancel failed: ${e.message}")
        }
    }

    private companion object {
        const val TAG = "RelayStt"
        const val CLOSE_NORMAL = 1000
    }
}
