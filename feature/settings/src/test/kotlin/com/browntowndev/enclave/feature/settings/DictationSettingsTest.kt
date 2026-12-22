package com.browntowndev.enclave.feature.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** ENC-1157: cloud transcription is offered only while signed in (Provided picker precedent). */
class DictationSettingsTest {
    @Test
    fun `signed in offers local and cloud transcription`() {
        assertEquals(
            listOf(TranscriptionModeUi.LOCAL, TranscriptionModeUi.CLOUD),
            transcriptionModeOptions(isSignedIn = true),
        )
    }

    @Test
    fun `signed out offers local transcription only`() {
        assertEquals(
            listOf(TranscriptionModeUi.LOCAL),
            transcriptionModeOptions(isSignedIn = false),
        )
    }
}
