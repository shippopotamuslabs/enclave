package com.browntowndev.enclave.core.data.media

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.port.media.StreamingAudioConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import tech.apter.junit.jupiter.robolectric.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class AndroidStreamingAudioPlayerTest {
    private lateinit var player: AndroidStreamingAudioPlayer
    private val fakeLogger: LoggingPort = FakeLoggingPort()

    @BeforeEach
    fun setUp() {
        player = AndroidStreamingAudioPlayer(fakeLogger)
    }

    @Test
    fun `startPlayback initializes with correct parameters`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO

            player.initialize(config)
            player.startPlayback()

            assertTrue(player.isInitialized())
        }

    @Test
    @DisplayName("SAP-STOP-004: enqueueChunk before initialize is a no-op")
    fun sapStop004_enqueueBeforeInitializeIsNoOp(): Unit =
        runBlocking {
            player.enqueueChunk(byteArrayOf(1, 2, 3))
            assertFalse(player.isInitialized())
        }

    @Test
    fun `stop does nothing when player not initialized`() {
        // Should not throw
        player.stop()
        assertFalse(player.isInitialized())
    }

    @Test
    fun `enqueueChunk accepts valid PCM data`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()

            // Valid PCM data is accepted (a throw here fails the test) and the
            // player stays initialized afterward.
            player.enqueueChunk(byteArrayOf(0, 1, 0, 1)) // 2 samples of 16-bit PCM
            assertTrue(player.isInitialized())
        }

    @Test
    fun `audio format config has correct default values`() {
        val config = StreamingAudioConfig.PCM_16_24KHZ_MONO

        assertEquals(24000, config.sampleRate)
        assertEquals(1, config.channels)
        assertEquals(16, config.bitsPerSample)
    }

    @Test
    fun `stop releases resources and requires re-initialize`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()
            assertTrue(player.isInitialized())

            player.stop()
            assertFalse(player.isInitialized())
        }

    @Test
    fun `re-initialize after stop creates new AudioTrack`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO

            // First initialization
            player.initialize(config)
            player.startPlayback()
            assertTrue(player.isInitialized())
            player.enqueueChunk(byteArrayOf(0, 1, 0, 1))

            // Stop and re-initialize
            player.stop()
            assertFalse(player.isInitialized())

            // Should be able to re-initialize and use again
            player.initialize(config)
            player.startPlayback()
            assertTrue(player.isInitialized())
            player.enqueueChunk(byteArrayOf(0, 1, 0, 1)) // Should not throw
        }

    @Test
    fun `stop is idempotent - calling multiple times does not throw`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()

            // Multiple stop calls should not throw
            player.stop()
            player.stop()
            player.stop()
            assertFalse(player.isInitialized())
        }

    @Test
    fun `multiple enqueueChunk calls keep the player initialized`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()

            // Successive chunks are all accepted (a throw fails the test); the
            // port exposes no byte counter, so the observable contract is that
            // the player remains initialized and stops cleanly afterward.
            player.enqueueChunk(byteArrayOf(0, 1, 0, 1))
            player.enqueueChunk(byteArrayOf(2, 3, 2, 3))
            player.enqueueChunk(byteArrayOf(4, 5, 4, 5))
            assertTrue(player.isInitialized())
            player.stop()
            assertFalse(player.isInitialized())
        }

    @Test
    fun `startPlayback throws when player not initialized`() {
        assertThrows<IllegalStateException> {
            player.startPlayback()
        }
    }

    @Test
    fun `sequential lifecycle - initialize play enqueue stop re-initialize play enqueue`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO

            // First cycle
            player.initialize(config)
            player.startPlayback()
            player.enqueueChunk(byteArrayOf(0, 1, 0, 1))
            player.stop()

            // Second cycle - should work cleanly after stop
            assertFalse(player.isInitialized())
            player.initialize(config)
            player.startPlayback()
            assertTrue(player.isInitialized())
            player.enqueueChunk(byteArrayOf(0, 1, 0, 1))
            player.stop()
            assertFalse(player.isInitialized())
        }

    @Test
    fun `initializing when already initialized re-creates AudioTrack`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO

            // First initialization
            player.initialize(config)
            player.startPlayback()
            assertTrue(player.isInitialized())

            // Re-initialize without stopping first
            player.initialize(config)
            player.startPlayback()
            assertTrue(player.isInitialized())

            // Should still be usable
            player.enqueueChunk(byteArrayOf(0, 1, 0, 1))
            player.stop()
        }

    @Test
    @DisplayName("SAP-STOP-005: enqueueChunk after stop without re-initialize is a no-op")
    fun sapStop005_enqueueAfterStopIsNoOp(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()
            player.enqueueChunk(byteArrayOf(0, 1, 0, 1))
            player.stop()

            player.enqueueChunk(byteArrayOf(0, 1, 0, 1))
            assertFalse(player.isInitialized())
        }

    @Test
    fun `stop after stop is safe`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()
            player.stop()

            // Second stop should not throw
            player.stop()
            assertFalse(player.isInitialized())
        }

    @Test
    fun `enqueueChunk with large data does not throw`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()

            // Large chunk (48KB = 1 second of 24kHz 16-bit mono PCM) is accepted
            // (a throw fails the test) and the player stays initialized.
            val largeChunk = ByteArray(48000) { (it % 256).toByte() }
            player.enqueueChunk(largeChunk)
            assertTrue(player.isInitialized())
        }

    @Test
    @DisplayName("SAP-STOP-001: stop during large enqueueChunk write does not throw")
    fun sapStop001_stopDuringLargeEnqueueDoesNotThrow(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()

            val enqueueJob =
                launch(Dispatchers.IO) {
                    player.enqueueChunk(ByteArray(48_000) { (it % 256).toByte() })
                }
            delay(1)
            player.stop()
            enqueueJob.join()
            assertFalse(player.isInitialized())
        }

    @Test
    @DisplayName("SAP-STOP-002: stop during concurrent enqueueChunk jobs does not throw")
    fun sapStop002_stopDuringConcurrentEnqueuesDoesNotThrow(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()

            val jobs =
                List(4) {
                    launch(Dispatchers.IO) {
                        player.enqueueChunk(ByteArray(24_000) { (it % 256).toByte() })
                    }
                }
            delay(1)
            player.stop()
            jobs.forEach { it.join() }
            assertFalse(player.isInitialized())
        }

    @Test
    @DisplayName("SAP-STOP-003: stop while streaming small chunks does not throw")
    fun sapStop003_stopMidStreamSmallChunksDoesNotThrow(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO
            player.initialize(config)
            player.startPlayback()

            val streamJob =
                launch(Dispatchers.IO) {
                    repeat(20) { index ->
                        player.enqueueChunk(byteArrayOf(index.toByte(), (index + 1).toByte()))
                    }
                }
            delay(1)
            player.stop()
            streamJob.join()
            assertFalse(player.isInitialized())
        }

    @Test
    fun `multiple small chunks then stop then re-initialize lifecycle`(): Unit =
        runBlocking {
            val config = StreamingAudioConfig.PCM_16_24KHZ_MONO

            player.initialize(config)
            player.startPlayback()

            // Simulate streaming: enqueue many small chunks
            repeat(10) { i ->
                player.enqueueChunk(byteArrayOf(i.toByte(), (i + 1).toByte()))
            }

            player.stop()
            assertFalse(player.isInitialized())

            // Re-initialize for next utterance
            player.initialize(config)
            player.startPlayback()
            assertTrue(player.isInitialized())

            player.enqueueChunk(byteArrayOf(0, 1, 0, 1))
            player.stop()
            assertFalse(player.isInitialized())
        }
}
