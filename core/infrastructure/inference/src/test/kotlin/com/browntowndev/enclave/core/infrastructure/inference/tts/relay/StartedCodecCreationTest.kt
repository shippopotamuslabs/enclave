package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.IOException

/**
 * Leak regression for the MP3 decoder codec creation (ENC-1167 F5):
 * when configure/start throws, the created instance is released
 * before the failure propagates, and the caller holds no instance —
 * a retry creates a fresh one instead of accumulating leaks.
 */
class StartedCodecCreationTest {
    private class FakeCodec(
        var failConfigureStart: Boolean = false,
    ) {
        var releaseCount = 0
            private set

        fun configureStart() {
            if (failConfigureStart) throw IOException("configure boom")
        }

        fun release() {
            releaseCount++
        }
    }

    @Test
    fun `configure failure releases the created codec and a retry creates a fresh instance`() {
        val createdInstances = mutableListOf<FakeCodec>()
        var creations = 0

        repeat(2) {
            assertThrows(IOException::class.java) {
                createStartedCodec<FakeCodec>(
                    create = {
                        creations++
                        FakeCodec(failConfigureStart = true).also { createdInstances += it }
                    },
                    configureStart = { it.configureStart() },
                    release = { it.release() },
                )
            }
        }

        assertEquals(2, creations)
        assertEquals(listOf(1, 1), createdInstances.map { it.releaseCount })
    }

    @Test
    fun `successful creation returns the instance without releasing it`() {
        val instance = FakeCodec()

        val started =
            createStartedCodec<FakeCodec>(
                create = { instance },
                configureStart = { it.configureStart() },
                release = { it.release() },
            )

        assertSame(instance, started)
        assertEquals(0, instance.releaseCount)
    }
}
