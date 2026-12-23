package com.browntowndev.enclave.core.infrastructure.inference.speech

import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Wire shapes of the Enclave speech relay STT session (ENC-1166),
 * mirroring `relay/src/protocol.ts` exactly:
 *
 * - Client -> relay, first text frame:
 *   `{"type":"start","kind":"stt","idToken":"...","credentialId":"..."}`
 *   with `credentialId` omitted when absent (a present
 *   `credentialId` selects the caller's BYOK vault branch server-side;
 *   absent is the metered Provided branch).
 * - Relay -> client, text: `ready` (`sessionId`, `kind`), cumulative
 *   `partial` (`text`), terminal `final` (`text`), or `error`
 *   (`reason` stable kebab-case code, mapped once here to the typed
 *   [StreamingSttFailure]; unrecognized reasons -> `UNAVAILABLE`).
 * - Client -> relay after `ready`: binary signed 16-bit LE mono PCM
 *   at 16 kHz, then `{"type":"finish"}`; `{"type":"cancel"}` (or a
 *   disconnect) discards the session with no final.
 *
 * Parsing is tolerant: unknown frame types and malformed known-type
 * payloads decode to [RelayFrame.Unknown] and are ignored by the
 * client session, matching the relay's forward-compatible stance.
 * No token, transcript, or audio content is ever logged here.
 */
internal object RelaySttProtocol {
    /** Deployed Cloud Run relay STT endpoint (path per `relay/src/index.ts`). */
    const val RELAY_STT_ENDPOINT_URL =
        "wss://enclave-speech-relay-849232019603.us-central1.run.app/v1/speech/realtime"

    /** PCM16 mono sample rate the relay consumes (protocol.ts `PCM16_16KHZ_*`). */
    const val SAMPLE_RATE_HZ = 16_000

    /**
     * Audio bytes buffered client-side before `ready` (~5 s PCM16,
     * mirroring the relay's pending-audio cap in `relay/src/session.ts`).
     */
    const val MAX_PENDING_AUDIO_BYTES = 160_000

    /** Exact finish frame sent after the last audio chunk (protocol.ts). */
    const val FINISH_FRAME = """{"type":"finish"}"""

    /** Exact cancel frame sent when the caller aborts (protocol.ts). */
    const val CANCEL_FRAME = """{"type":"cancel"}"""

    private val json = Json { ignoreUnknownKeys = true }

    fun encodeStart(
        idToken: String,
        credentialId: String?,
    ): String =
        buildJsonObject {
            put("type", "start")
            put("kind", "stt")
            put("idToken", idToken)
            credentialId?.let { put("credentialId", it) }
        }.toString()

    /** The single wire-reason -> typed-failure mapping (protocol.ts reason codes). */
    private val wireFailures =
        mapOf(
            "unauthenticated" to StreamingSttFailure.UNAUTHENTICATED,
            "entitlement_required" to StreamingSttFailure.ENTITLEMENT_REQUIRED,
            "rate_limited" to StreamingSttFailure.RATE_LIMITED,
            "provider-rate-limited" to StreamingSttFailure.PROVIDER_RATE_LIMITED,
            "allowance_exhausted" to StreamingSttFailure.ALLOWANCE_EXHAUSTED,
            "credential_not_found" to StreamingSttFailure.CREDENTIAL_NOT_FOUND,
            "cloud-unconfigured" to StreamingSttFailure.CLOUD_UNCONFIGURED,
            "protocol" to StreamingSttFailure.PROTOCOL,
            "protocol-timeout" to StreamingSttFailure.PROTOCOL_TIMEOUT,
            "provider-unavailable" to StreamingSttFailure.PROVIDER_UNAVAILABLE,
            "provider-invalid" to StreamingSttFailure.PROVIDER_INVALID,
            "empty-transcript" to StreamingSttFailure.EMPTY_TRANSCRIPT,
            "internal" to StreamingSttFailure.INTERNAL,
        )

    fun failureForWire(reason: String): StreamingSttFailure = wireFailures[reason] ?: StreamingSttFailure.UNAVAILABLE

    fun parse(text: String): RelayFrame {
        val root =
            runCatching { json.parseToJsonElement(text) as? JsonObject }
                .getOrNull() ?: return RelayFrame.Unknown
        return when (stringField(root, "type")) {
            "ready" -> readyFrame(root)
            "partial" -> textOf(root)?.let { RelayFrame.Partial(it) } ?: RelayFrame.Unknown
            "final" -> textOf(root)?.let { RelayFrame.Final(it) } ?: RelayFrame.Unknown
            "done" -> RelayFrame.Done
            "error" -> errorFrame(root)
            else -> RelayFrame.Unknown
        }
    }

    private fun readyFrame(root: JsonObject): RelayFrame =
        if (stringField(root, "sessionId") != null && stringField(root, "kind") != null) {
            RelayFrame.Ready
        } else {
            RelayFrame.Unknown
        }

    private fun errorFrame(root: JsonObject): RelayFrame =
        stringField(root, "reason")?.let { RelayFrame.Error(failureForWire(it)) } ?: RelayFrame.Unknown

    private fun stringField(
        root: JsonObject,
        key: String,
    ): String? = (root[key] as? JsonPrimitive)?.contentOrNull

    private fun textOf(root: JsonObject): String? = stringField(root, "text")
}

/** Parsed relay -> client frame; [Unknown] covers anything unrecognized. */
internal sealed interface RelayFrame {
    /** Upstream accepted; session id/kind are validated then dropped (no reader). */
    data object Ready : RelayFrame

    data class Partial(
        val text: String,
    ) : RelayFrame

    data class Final(
        val text: String,
    ) : RelayFrame

    /** TTS-only terminal frame; ignored by the STT client. */
    data object Done : RelayFrame

    data class Error(
        val failure: StreamingSttFailure,
    ) : RelayFrame

    data object Unknown : RelayFrame
}
