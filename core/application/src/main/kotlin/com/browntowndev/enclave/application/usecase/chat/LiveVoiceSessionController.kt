package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.application.port.media.LiveVoiceSessionPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Owns the active [LiveVoiceSessionPort] on behalf of feature coordinators
 * (ENC-786): feature code routes every session operation through this
 * application-layer controller instead of holding the raw session port.
 *
 * Opening is split in two so a stale open cannot hijack the controller:
 * [open] returns the [LiveVoiceSessionOpenResult] WITHOUT attaching its
 * session, and the coordinator calls [attach] only after its generation
 * check passes. A result that is never attached is never routed to, and
 * the coordinator owns closing it.
 */
open class LiveVoiceSessionController
    @Inject
    constructor(
        private val liveVoiceSessionUseCase: LiveVoiceSessionUseCase,
    ) {
        private var session: LiveVoiceSessionPort? = null

        /**
         * Opens a new session via [LiveVoiceSessionUseCase] and returns the
         * full result. Does NOT attach the session: [events], [sendAudio],
         * and the other operations keep targeting the previously attached
         * session (if any) until [attach] is called.
         */
        open suspend fun open(): Result<LiveVoiceSessionOpenResult> = liveVoiceSessionUseCase()

        /**
         * Attaches [session] as the active session, closing any session it
         * replaces. Attaching the already-active session is a no-op.
         */
        open suspend fun attach(session: LiveVoiceSessionPort) {
            val replaced = this.session
            if (replaced === session) return
            this.session = session
            if (replaced != null) {
                suspendRunCatching { replaced.close() }
            }
        }

        open fun events(): Flow<LiveVoiceEvent> = session?.events() ?: emptyFlow()

        open suspend fun sendAudio(pcm16: ByteArray) {
            session?.sendAudio(pcm16)
        }

        open suspend fun cancelAssistantResponse() {
            session?.cancelAssistantResponse()
        }

        open suspend fun sendToolResult(
            callId: String,
            name: String,
            resultJson: String,
        ) {
            session?.sendToolResult(callId, name, resultJson)
        }

        /**
         * Detaches the active session synchronously and closes it inside
         * [scope] under [NonCancellable], reporting failures to [onFailure].
         * No-op when no session is active.
         */
        open fun closeIn(
            scope: CoroutineScope,
            onFailure: (Throwable) -> Unit,
        ) {
            val toClose = session
            session = null
            if (toClose == null) return
            scope.launch {
                withContext(NonCancellable) {
                    runCatching { toClose.close() }.onFailure(onFailure)
                }
            }
        }
    }
