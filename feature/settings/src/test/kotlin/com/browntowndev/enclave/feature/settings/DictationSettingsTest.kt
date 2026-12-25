package com.browntowndev.enclave.feature.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DictationSettingsTest {
    @Test
    fun `signed in offers local and cloud transcription`() {
        assertEquals(
            listOf(TranscriptionModeUi.LOCAL, TranscriptionModeUi.CLOUD),
            transcriptionModeOptions(AccountPresenceUi.SIGNED_IN),
        )
    }

    @Test
    fun `no account offers local transcription only`() {
        assertEquals(
            listOf(TranscriptionModeUi.LOCAL),
            transcriptionModeOptions(AccountPresenceUi.NO_ACCOUNT),
        )
    }
}
