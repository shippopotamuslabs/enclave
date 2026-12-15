package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.application.port.media.LiveVoiceSession
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Owns the active [LiveVoiceSession] on behalf of feature coordinators
 * (ENC-786): feature code routes every session operation through this
 * application-layer controller instead of holding the raw session port.
 * Opening a session delegates to [LiveVoiceSessionUseCase]; the returned
 * asset is the only session detail feature code receives.
 */
open class LiveVoiceSessionController
    @Inject
    constructor(
        private val liveVoiceSessionUseCase: LiveVoiceSessionUseCase,
    ) {
        private var session: LiveVoiceSession? = null

        open suspend fun open(): Result<LiveVoiceProviderAsset> =
            liveVoiceSessionUseCase().map { openResult ->
                session = openResult.session
                openResult.asset
            }

        open fun hasActiveSession(): Boolean = session != null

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
