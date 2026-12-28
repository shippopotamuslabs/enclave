package com.browntowndev.enclave.core.ui.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VoiceTrailingModeTest {
    @Test
    fun `empty field during generation is Stop and text is Send`() {
        assertEquals(VoiceTrailingMode.Stop, voiceTrailingMode(isGenerating = true, isRecording = false, sending = false))
        assertEquals(VoiceTrailingMode.Send, voiceTrailingMode(isGenerating = true, isRecording = false, sending = true))
        assertEquals(VoiceTrailingClick.Stop, voiceTrailingClick(VoiceTrailingMode.Stop, isRecording = false))
        assertEquals(VoiceTrailingClick.Send, voiceTrailingClick(VoiceTrailingMode.Send, isRecording = false))
        assertEquals("Stop", voiceActionDescription(VoiceTrailingMode.Stop))
        assertEquals("Send", voiceActionDescription(VoiceTrailingMode.Send))
        assertEquals(true, voiceActionEnabled(VoiceTrailingMode.Send, isRecording = false, canStop = true, isGlobalInferenceBlocked = false))
        assertEquals(false, voiceActionEnabled(VoiceTrailingMode.Stop, isRecording = false, canStop = false, isGlobalInferenceBlocked = false))
    }

    @Test
    fun `recording stays Stop on the icon and clicks the mic control`() {
        val mode = voiceTrailingMode(isGenerating = false, isRecording = true, sending = true)
        assertEquals(VoiceTrailingMode.Stop, mode)
        assertEquals(VoiceTrailingClick.Mic, voiceTrailingClick(mode, isRecording = true))
        assertEquals(true, voiceActionEnabled(mode, isRecording = true, canStop = false, isGlobalInferenceBlocked = true))
    }

    @Test
    fun `in-turn Send stays enabled while the on-device lock is held`() {
        val send = VoiceTrailingMode.Send
        assertEquals(true, voiceActionEnabled(send, isRecording = false, canStop = true, isGlobalInferenceBlocked = true, isGenerating = true))
        assertEquals(false, voiceActionEnabled(send, isRecording = false, canStop = true, isGlobalInferenceBlocked = true, isGenerating = false))
    }

    @Test
    fun `a surface without a steer slot stays on Stop while generating`() {
        val mode = voiceTrailingMode(isGenerating = true, isRecording = false, sending = true, stopWhileGenerating = true)
        assertEquals(VoiceTrailingMode.Stop, mode)
    }

    @Test
    fun `idle empty field is the mic`() {
        val mode = voiceTrailingMode(isGenerating = false, isRecording = false, sending = false)
        assertEquals(VoiceTrailingMode.Mic, mode)
        assertEquals(VoiceTrailingClick.Mic, voiceTrailingClick(mode, isRecording = false))
        assertEquals("Voice input", voiceActionDescription(mode))
    }
}
