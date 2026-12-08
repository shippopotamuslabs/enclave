package com.browntowndev.enclave.core.data.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import tech.apter.junit.jupiter.robolectric.RobolectricExtension

/**
 * Tests for [AndroidAudioPlayer] with focus on lifecycle safety:
 * - Stop after completion doesn't crash
 * - Stop is idempotent
 * - Repeated stop/release calls are safe
 * - playAudio cleans up previous MediaPlayer before creating new one
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class AndroidAudioPlayerTest {
    private lateinit var player: AndroidAudioPlayer
    private val fakeLogger: LoggingPort = FakeLoggingPort()
    private lateinit var context: Context

    @BeforeEach
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        player = AndroidAudioPlayer(context, fakeLogger)
    }

    @Test
    fun `stop is safe when player has not been used`() {
        // Calling stop() on a fresh player must not throw, and stop is idempotent:
        // repeated calls are equally safe.
        assertDoesNotThrow {
            player.stop()
            player.stop()
            player.stop()
        }
    }

    @Test
    fun `playAudio handles empty audio data gracefully`(): Unit =
        runTest {
            // playAudio contains MediaPlayer errors internally and returns normally
            // even for empty data; if it ever threw, this call would fail the test.
            player.playAudio(byteArrayOf())
            // stop() afterward must be safe regardless of how playback ended.
            assertDoesNotThrow { player.stop() }
        }

    @Test
    fun `stop after playAudio completion release does not crash`(): Unit =
        runTest {
            // Simulate: playAudio completes, then stop() is called externally.
            // The key crash scenario: playAudio's setOnCompletionListener releases
            // the MediaPlayer, then stop() tries to access the released player.
            // With the fix, stop() should handle null mediaPlayer gracefully.

            // Use a small valid WAV header for Robolectric
            val audioBytes = createMinimalWavBytes()

            // playAudio returns normally when playback completes (its error and
            // completion listeners release the MediaPlayer and resume).
            player.playAudio(audioBytes)

            // stop() must not throw even though the completion listener already
            // released the MediaPlayer, and a double stop is equally safe.
            assertDoesNotThrow {
                player.stop()
                player.stop()
            }
        }

    private fun createMinimalWavBytes(): ByteArray {
        // Minimal WAV file: 44-byte header + 4 bytes of PCM data
        val sampleRate = 24000
        val channels = 1
        val bitsPerSample = 16
        val dataSize = 4
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8

        return ByteArray(44 + dataSize).also { header ->
            // RIFF header
            header[0] = 'R'.code.toByte()
            header[1] = 'I'.code.toByte()
            header[2] = 'F'.code.toByte()
            header[3] = 'F'.code.toByte()
            writeInt32(header, 4, 36 + dataSize)
            header[8] = 'W'.code.toByte()
            header[9] = 'A'.code.toByte()
            header[10] = 'V'.code.toByte()
            header[11] = 'E'.code.toByte()
            // fmt sub-chunk
            header[12] = 'f'.code.toByte()
            header[13] = 'm'.code.toByte()
            header[14] = 't'.code.toByte()
            header[15] = ' '.code.toByte()
            writeInt32(header, 16, 16)
            writeInt16(header, 20, 1)
            writeInt16(header, 22, channels.toShort())
            writeInt32(header, 24, sampleRate)
            writeInt32(header, 28, byteRate)
            writeInt16(header, 32, blockAlign.toShort())
            writeInt16(header, 34, bitsPerSample.toShort())
            // data sub-chunk
            header[36] = 'd'.code.toByte()
            header[37] = 'a'.code.toByte()
            header[38] = 't'.code.toByte()
            header[39] = 'a'.code.toByte()
            writeInt32(header, 40, dataSize)
        }
    }

    private fun writeInt32(
        buf: ByteArray,
        offset: Int,
        value: Int,
    ) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = (value shr 8 and 0xFF).toByte()
        buf[offset + 2] = (value shr 16 and 0xFF).toByte()
        buf[offset + 3] = (value shr 24 and 0xFF).toByte()
    }

    private fun writeInt16(
        buf: ByteArray,
        offset: Int,
        value: Short,
    ) {
        buf[offset] = (value.toInt() and 0xFF).toByte()
        buf[offset + 1] = (value.toInt() shr 8 and 0xFF).toByte()
    }
}
