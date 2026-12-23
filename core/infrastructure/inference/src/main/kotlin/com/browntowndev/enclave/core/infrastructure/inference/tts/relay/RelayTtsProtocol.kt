package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import com.browntowndev.enclave.domain.model.error.InferenceException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Wire shapes of the speech-relay TTS session (ENC-1167), mirroring
 * `relay/src/protocol.ts` exactly:
 *
 * - Client first frame: `{"type":"start","kind":"tts","idToken":"..."}`
 *   with `credentialId`/`voice` present only when set (never null —
 *   the relay parser rejects unknown shapes).
 * - Client utterance: `{"type":"text","text":"..."}` (voice rides the
 *   start frame only; the relay rejects a mismatched repeat).
 * - Client cancel: `{"type":"cancel"}`.
 * - Server text frames: `ready` (upstream live), `done` (terminal
 *   success, after binary MP3 chunks), `error` with a stable kebab
 *   `reason`. Binary frames are raw MP3 (xAI `codec=mp3`, 128 kbps,
 *   24 kHz — `relay/src/xaiClient.ts`).
 *
 * Nothing here logs frame payloads: text and tokens never reach logs.
 */
internal object RelayTtsProtocol {
    /** Deployed Cloud Run relay endpoint (`relay/README.md` stable URL). */
    const val SPEECH_RELAY_URL = "wss://enclave-speech-relay-849232019603.us-central1.run.app/v1/speech/realtime"

    /** Mirrors `MAX_TTS_TEXT_CHARS` in `relay/src/protocol.ts`. */
    const val MAX_TTS_TEXT_CHARS = 4096

    /** Normal WebSocket close code the relay uses after `done`/cancel. */
    const val NORMAL_CLOSE_CODE = 1000

    val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

    fun startFrameJson(
        idToken: String,
        credentialId: String?,
        voice: String?,
    ): String =
        json.encodeToString(
            RelayStartFrame.serializer(),
            RelayStartFrame(idToken = idToken, credentialId = credentialId, voice = voice),
        )

    fun textFrameJson(text: String): String =
        json.encodeToString(RelayTextFrame.serializer(), RelayTextFrame(text = text))

    fun cancelFrameJson(): String =
        json.encodeToString(RelayCancelFrame.serializer(), RelayCancelFrame())

    // The parse exception is deliberately not logged: its message can
    // embed the peer frame text, which must never reach logs.
    // Non-primitive `type`/`reason` values (object/array) are Malformed,
    // never a throw out of the socket listener.
    @Suppress("SwallowedException")
    fun parseServerFrame(text: String): RelayServerFrame =
        try {
            parseServerFrameOrNull(text)
        } catch (e: Exception) {
            RelayServerFrame.Malformed
        }

    @Suppress("SwallowedException")
    private fun parseServerFrameOrNull(text: String): RelayServerFrame {
        val element =
            try {
                json.parseToJsonElement(text) as? JsonObject
            } catch (e: Exception) {
                null
            } ?: return RelayServerFrame.Malformed
        val typeElement = element["type"] ?: return RelayServerFrame.Unknown
        val type = (typeElement as? JsonPrimitive)?.content ?: return RelayServerFrame.Malformed
        return when (type) {
            "ready" -> RelayServerFrame.Ready
            "done" -> RelayServerFrame.Done
            "error" -> {
                val reason =
                    (element["reason"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                if (reason == null) RelayServerFrame.Malformed else RelayServerFrame.Error(reason)
            }
            else -> RelayServerFrame.Unknown
        }
    }

    /**
     * Relay `error` reason codes (`relay/src/session.ts`, close codes in
     * `protocol.ts`) mapped onto the typed failures so callers keep
     * reacting distinctly (re-auth, entitlement, allowance, retry).
     * The shared billing/session reasons reuse
     * [ProvidedInferenceException]; relay-only reasons map to
     * [SpeechRelayException].
     */
    fun mapErrorReason(reason: String): InferenceException =
        when (reason) {
            "unauthenticated" -> ProvidedInferenceException.Unauthenticated()
            "entitlement_required" -> ProvidedInferenceException.EntitlementRequired(reason)
            "allowance_exhausted" -> ProvidedInferenceException.AllowanceExhausted()
            "rate_limited" -> ProvidedInferenceException.RateLimited()
            "credential_not_found" -> SpeechRelayException.CredentialNotFound()
            "cloud-unconfigured" -> ProvidedInferenceException.Upstream(HTTP_UNCONFIGURED, reason)
            "protocol", "protocol-timeout" -> SpeechRelayException.ProtocolFailure(reason)
            else -> ProvidedInferenceException.Upstream(HTTP_INTERNAL, reason)
        }

    private const val HTTP_UNCONFIGURED = 503
    private const val HTTP_INTERNAL = 1011
}

@Serializable
internal data class RelayStartFrame(
    val type: String = "start",
    val kind: String = "tts",
    val idToken: String,
    val credentialId: String? = null,
    val voice: String? = null,
)

@Serializable
internal data class RelayTextFrame(
    val type: String = "text",
    val text: String,
)

@Serializable
internal data class RelayCancelFrame(
    val type: String = "cancel",
)

/** Parsed relay-to-client text frame; binary frames bypass this type. */
internal sealed interface RelayServerFrame {
    /** Upstream session live; the client may send its text frame now. */
    data object Ready : RelayServerFrame

    /** Utterance complete; the relay closes 1000 right after. */
    data object Done : RelayServerFrame

    /** Terminal failure carrying the relay's stable reason code. */
    data class Error(val reason: String) : RelayServerFrame

    /** Well-formed JSON with an unrecognized `type`; logged and ignored. */
    data object Unknown : RelayServerFrame

    /** Not JSON, or an `error` frame without a usable `reason`. */
    data object Malformed : RelayServerFrame
}
