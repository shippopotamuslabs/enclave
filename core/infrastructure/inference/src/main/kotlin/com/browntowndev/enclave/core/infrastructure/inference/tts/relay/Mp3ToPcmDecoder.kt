package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import android.media.MediaCodec
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Stateful streaming MP3-to-PCM decoder seam (ENC-1167).
 *
 * The speech relay forwards MP3 chunks (xAI `codec=mp3`, 128 kbps,
 * 24 kHz), while the low-latency streaming playback path
 * (`StreamingAudioPlayerPort`, `PCM_16_24KHZ_MONO`) consumes raw PCM.
 * Production decoding is [MediaCodecMp3ToPcmDecoder]; unit tests inject
 * a fake through the service's decoder factory. Implementations are
 * confined to one session: feed chunks in arrival order, [flush] at
 * end of stream, then [release] exactly the session's resources.
 */
internal interface Mp3ToPcmDecoder {
    /** Decodes one MP3 chunk; returns the PCM produced so far (possibly empty). */
    fun decode(chunk: ByteArray): ByteArray

    /** Drains any PCM still buffered after the final chunk (EOS). */
    fun flush(): ByteArray

    /** Releases native resources; safe to call more than once. */
    fun release()
}

/**
 * [MediaCodec] `audio/mpeg` decoder producing 16-bit PCM at the
 * stream's own sample rate (24 kHz from the relay) and channel count.
 * All entry points are synchronized: callbacks arrive on the socket
 * reader thread while cancellation can release from the collector.
 */
internal class MediaCodecMp3ToPcmDecoder(
    private val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    private val channelCount: Int = DEFAULT_CHANNEL_COUNT,
    private val codecCreator: () -> MediaCodec = { MediaCodec.createDecoderByType(MIME_TYPE_MP3) },
) : Mp3ToPcmDecoder {
    private val lock = Any()
    private val released = AtomicBoolean(false)
    private var codec: MediaCodec? = null

    override fun decode(chunk: ByteArray): ByteArray =
        synchronized(lock) {
            check(!released.get()) { "MP3 decoder already released" }
            val active = requireCodec()
            feed(active, chunk)
            drain(active, endOfStream = false)
        }

    override fun flush(): ByteArray =
        synchronized(lock) {
            val active = codec ?: return@synchronized ByteArray(0)
            queueEndOfStream(active)
            drain(active, endOfStream = true)
        }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        synchronized(lock) {
            codec?.let { active ->
                runCatching { active.stop() }
                runCatching { active.release() }
            }
            codec = null
        }
    }

    private fun requireCodec(): MediaCodec {
        codec?.let { return it }
        val created =
            createStartedCodec(
                create = codecCreator,
                configureStart = { instance ->
                    val format =
                        MediaFormat.createAudioFormat(MIME_TYPE_MP3, sampleRate, channelCount)
                    instance.configure(format, null, null, 0)
                    instance.start()
                },
                release = { instance -> instance.release() },
            )
        codec = created
        return created
    }

    private fun feed(
        active: MediaCodec,
        chunk: ByteArray,
    ) {
        var offset = 0
        while (offset < chunk.size) {
            val index = active.dequeueInputBuffer(DEQUEUE_TIMEOUT_MS.toLong())
            check(index >= 0) { "MP3 decoder input buffer unavailable" }
            val buffer = active.getInputBuffer(index) ?: error("MP3 decoder input buffer is null")
            val count = minOf(buffer.capacity(), chunk.size - offset)
            buffer.clear()
            buffer.put(chunk, offset, count)
            active.queueInputBuffer(index, 0, count, 0, 0)
            offset += count
        }
    }

    private fun queueEndOfStream(active: MediaCodec) {
        val index = active.dequeueInputBuffer(DEQUEUE_TIMEOUT_MS.toLong())
        // Fail loudly instead of silently truncating the tail: flush()
        // surfaces this as a typed failure, never a false-success Done.
        check(index >= 0) { "MP3 decoder input buffer unavailable at end of stream" }
        active.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
    }

    private fun drain(
        active: MediaCodec,
        endOfStream: Boolean,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var finished = false
        while (!finished) {
            val timeout =
                if (endOfStream) DEQUEUE_TIMEOUT_MS.toLong() else TRY_AGAIN_TIMEOUT_MS.toLong()
            val index = active.dequeueOutputBuffer(info, timeout)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> finished = true
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                index < 0 -> finished = true
                else -> {
                    val buffer = active.getOutputBuffer(index)
                    if (buffer != null && info.size > 0) {
                        val bytes = ByteArray(info.size)
                        buffer.position(info.offset)
                        buffer.get(bytes)
                        output.write(bytes)
                    }
                    finished = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    active.releaseOutputBuffer(index, false)
                }
            }
        }
        return output.toByteArray()
    }

    private companion object {
        const val MIME_TYPE_MP3 = "audio/mpeg"
        const val DEFAULT_SAMPLE_RATE = 24_000
        const val DEFAULT_CHANNEL_COUNT = 1
        const val DEQUEUE_TIMEOUT_MS = 10_000
        const val TRY_AGAIN_TIMEOUT_MS = 0
    }
}

/**
 * Creates an instance and runs [configureStart] on it, releasing the
 * instance before rethrowing if configuration/start fails: a failed
 * creation never leaks the native resource, and a retry by the caller
 * creates a fresh instance instead of accumulating abandoned ones.
 */
internal fun <T> createStartedCodec(
    create: () -> T,
    configureStart: (T) -> Unit,
    release: (T) -> Unit,
): T {
    val created = create()
    try {
        configureStart(created)
    } catch (e: Exception) {
        runCatching { release(created) }
        throw e
    }
    return created
}
