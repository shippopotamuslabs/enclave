package com.browntowndev.enclave.core.ui.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VoiceTrailingActionTest {
    @Test
    fun `empty field during generation is Stop and text is Send`() {
        val stop = resolveVoiceTrailingAction(
            isGenerating = true,
            isRecording = false,
            sending = false,
            canStop = true,
            isGlobalInferenceBlocked = false,
        )
        assertEquals(Icons.Default.Stop, stop.icon)
        assertEquals(StandardTrailingActionTint.Error, stop.tintRole)
        assertEquals("Stop", stop.description)
        assertEquals(VoiceTrailingClick.Stop, stop.click)
        assertEquals(true, stop.enabled)
        assertEquals(
            false,
            resolveVoiceTrailingAction(
                isGenerating = true,
                isRecording = false,
                sending = false,
                canStop = false,
                isGlobalInferenceBlocked = false,
            ).enabled,
        )

        val send = resolveVoiceTrailingAction(
            isGenerating = true,
            isRecording = false,
            sending = true,
            canStop = true,
            isGlobalInferenceBlocked = false,
        )
        assertEquals(Icons.AutoMirrored.Filled.Send, send.icon)
        assertEquals(StandardTrailingActionTint.Primary, send.tintRole)
        assertEquals("Send", send.description)
        assertEquals(VoiceTrailingClick.Send, send.click)
        assertEquals(true, send.enabled)
    }

    @Test
    fun `recording stays Stop on the icon and clicks the mic control`() {
        val action = resolveVoiceTrailingAction(
            isGenerating = false,
            isRecording = true,
            sending = true,
            canStop = false,
            isGlobalInferenceBlocked = true,
        )
        assertEquals(Icons.Default.Stop, action.icon)
        assertEquals(StandardTrailingActionTint.Error, action.tintRole)
        assertEquals("Stop", action.description)
        assertEquals(VoiceTrailingClick.Mic, action.click)
        assertEquals(true, action.enabled)
    }

    @Test
    fun `in-turn Send stays enabled while the on-device lock is held`() {
        assertEquals(
            true,
            resolveVoiceTrailingAction(
                isGenerating = true,
                isRecording = false,
                sending = true,
                canStop = true,
                isGlobalInferenceBlocked = true,
            ).enabled,
        )
        assertEquals(
            false,
            resolveVoiceTrailingAction(
                isGenerating = false,
                isRecording = false,
                sending = true,
                canStop = true,
                isGlobalInferenceBlocked = true,
            ).enabled,
        )
    }

    @Test
    fun `idle empty field is the mic`() {
        val action = resolveVoiceTrailingAction(
            isGenerating = false,
            isRecording = false,
            sending = false,
            canStop = false,
            isGlobalInferenceBlocked = false,
        )
        assertEquals(Icons.Default.Mic, action.icon)
        assertEquals(StandardTrailingActionTint.Resting, action.tintRole)
        assertEquals("Voice input", action.description)
        assertEquals(VoiceTrailingClick.Mic, action.click)
        assertEquals(true, action.enabled)
        assertEquals(
            false,
            resolveVoiceTrailingAction(
                isGenerating = false,
                isRecording = false,
                sending = false,
                canStop = false,
                isGlobalInferenceBlocked = true,
            ).enabled,
        )
    }
}
