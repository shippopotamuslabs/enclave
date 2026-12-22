package com.browntowndev.enclave.core.infrastructure.inference.media

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Caller-guarantee coverage for the @SuppressLint("MissingPermission") on
 * RealtimeAudioCaptureImpl.createCaptureAudioRecord: captureEvents must
 * refuse to start when RECORD_AUDIO is not granted (ENC-943).
 */
@ExtendWith(RobolectricExtension::class)
class RealtimeAudioCaptureImplTest {
    @Test
    fun captureEvents_permissionDenied_throwsBeforeRecording() =
        runTest {
            val capture = RealtimeAudioCaptureImpl(ApplicationProvider.getApplicationContext())

            val error =
                try {
                    capture.captureEvents(sampleRate = 16_000).first()
                    fail<IllegalArgumentException>("Expected IllegalArgumentException for missing RECORD_AUDIO")
                } catch (e: IllegalArgumentException) {
                    e
                }

            assertTrue(
                error.message.orEmpty().contains("RECORD_AUDIO permission is required"),
                "Unexpected message: ${error.message}",
            )
        }
}
