package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

internal const val SILENCE_FINALIZATION_MS = 10_000L
internal const val SPEECH_AMPLITUDE_THRESHOLD = 0.015
internal const val SPEECH_RMS_THRESHOLD = 0.02
/** Relay session audio cap: 600 s x 16 kHz (`relay/src/session.ts`). */
const val MAX_UTTERANCE_SAMPLES = 600 * 16_000
/** Post-finish bound on awaiting the relay final before local fallback. */
const val RELAY_FINAL_TIMEOUT_MS = 30_000L

internal data class AudioEnergy(
    val hasSpeech: Boolean,
    val rms: Float,
)

internal data class DictationPrefs(
    val mode: TranscriptionMode,
    val style: DictationStyle,
)

/**
 * Per-invocation dictation state (ENC-1166 review): the sample
 * buffer, the whisper lifecycle flag (set the moment the
 * engine initializes so the caller's finally always closes
 * it), and the relay outcome shared between the capture loop
 * and the relay collection job.
 */
internal class DictationSession {
    val buffer = mutableListOf<Float>()
    var whisperInitialized = false
    val relay = RelayOutcome()

    /**
     * Retains one speech chunk for local fallback (capped at
     * the relay's 600 s audio bound) and forwards the same
     * samples to the relay until it settles terminally.
     */
    fun recordChunk(
        chunk: FloatArray,
        relayAudio: Channel<FloatArray>?,
    ) {
        if (buffer.size < MAX_UTTERANCE_SAMPLES) {
            for (sample in chunk) {
                buffer.add(sample)
            }
        }
        if (!relay.isTerminal) {
            relayAudio?.trySend(chunk)
        }
    }
}

internal class RelayOutcome {
    var finalText: String? = null
    var failureReason: StreamingSttFailure? = null
    private val partialSeen = AtomicBoolean(false)

    val hasPartial: Boolean
        get() = partialSeen.get()

    /** A terminal relay event landed; stop feeding the session. */
    val isTerminal: Boolean
        get() = finalText != null || failureReason != null

    fun onPartial() {
        partialSeen.set(true)
    }
}

internal data class FallbackResolution(
    val transcript: String?,
    val modelMissing: Boolean,
)

internal fun shouldFinalize(
    speechActive: Boolean,
    lastSpeechMs: Long,
    startTimeMs: Long,
    nowMs: Long,
): Boolean =
    if (speechActive) {
        lastSpeechMs > 0L && nowMs - lastSpeechMs > SILENCE_FINALIZATION_MS
    } else {
        nowMs - startTimeMs > SILENCE_FINALIZATION_MS
    }

/**
 * Waits for the relay collection to settle after capture +
 * finish, bounded by [RELAY_FINAL_TIMEOUT_MS]; on expiry the
 * job is cancelled (the client sends its cancel frame via
 * awaitClose) and the session records [StreamingSttFailure.TIMEOUT]
 * so the caller falls back to local Whisper.
 */
internal suspend fun awaitRelaySettlement(
    relayJob: Job?,
    session: DictationSession,
) {
    if (relayJob == null) return
    val completed =
        withTimeoutOrNull(RELAY_FINAL_TIMEOUT_MS) {
            relayJob.join()
            true
        } == true
    if (!completed) {
        if (session.relay.finalText == null && session.relay.failureReason == null) {
            session.relay.failureReason = StreamingSttFailure.TIMEOUT
        }
        relayJob.cancel()
    }
}

internal fun cloudFailureMessage(failure: StreamingSttFailure): String =
    when (failure) {
        StreamingSttFailure.SIGNED_OUT -> "Cloud transcription needs you to sign in."
        StreamingSttFailure.UNAUTHENTICATED -> "Cloud transcription session expired. Sign in again."
        StreamingSttFailure.RATE_LIMITED, StreamingSttFailure.PROVIDER_RATE_LIMITED ->
            "Cloud transcription is busy. Try again in a moment."

        StreamingSttFailure.ENTITLEMENT_REQUIRED ->
            "Cloud transcription needs a plan that includes it."

        StreamingSttFailure.ALLOWANCE_EXHAUSTED ->
            "Cloud transcription allowance is used up for now."

        StreamingSttFailure.EMPTY_TRANSCRIPT -> "Cloud transcription returned no text."
        StreamingSttFailure.CREDENTIAL_NOT_FOUND,
        StreamingSttFailure.CLOUD_UNCONFIGURED,
        StreamingSttFailure.PROTOCOL,
        StreamingSttFailure.PROTOCOL_TIMEOUT,
        StreamingSttFailure.PROVIDER_UNAVAILABLE,
        StreamingSttFailure.PROVIDER_INVALID,
        StreamingSttFailure.INTERNAL,
        StreamingSttFailure.NETWORK_ERROR,
        StreamingSttFailure.UNAVAILABLE,
        StreamingSttFailure.CREDENTIAL_RESOLUTION_FAILED,
        StreamingSttFailure.TIMEOUT,
        -> "Cloud transcription is unavailable right now."
    }

internal fun FloatArray.calculateEnergy(): AudioEnergy {
    if (isEmpty()) return AudioEnergy(false, 0f)

    var absoluteSum = 0.0
    var squareSum = 0.0
    for (sample in this) {
        val value = sample.toDouble()
        absoluteSum += kotlin.math.abs(value)
        squareSum += value * value
    }

    val averageAmplitude = absoluteSum / size
    val rootMeanSquare = kotlin.math.sqrt(squareSum / size)
    val hasSpeech = averageAmplitude >= SPEECH_AMPLITUDE_THRESHOLD || rootMeanSquare >= SPEECH_RMS_THRESHOLD

    return AudioEnergy(hasSpeech, rootMeanSquare.toFloat())
}

internal fun String.withInitialText(initialText: String): String =
    when {
        initialText.isBlank() -> this
        isBlank() -> initialText.trim()
        else -> "${initialText.trim()} $this"
    }
