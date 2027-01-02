package com.browntowndev.enclave.core.ui.component.byok

import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenAiApiModeUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class BaseUrlInputNormalizationTest {
    @Test
    fun `pasted responses suffix strips and selects responses`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://proxy.example.test/v1/responses",
                currentMode = OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1", result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `pasted chat completions suffix strips and selects chat completions`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://proxy.example.test/v1/chat/completions",
                currentMode = OpenAiApiModeUi.RESPONSES,
            )
        assertEquals("https://proxy.example.test/v1", result.baseUrl)
        assertEquals(OpenAiApiModeUi.CHAT_COMPLETIONS, result.openaiApiMode)
    }

    @Test
    fun `trailing slash after a completed suffix strips with the suffix`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://proxy.example.test/v1/responses/",
                currentMode = OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1", result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `non-openai provider keeps suffix and trailing slash live`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.ANTHROPIC,
                raw = "https://proxy.example.test/v1/responses/",
                currentMode = OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1/responses/", result.baseUrl)
        assertEquals(OpenAiApiModeUi.CHAT_COMPLETIONS, result.openaiApiMode)
    }

    @Test
    fun `blank input transitions to null`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "  ",
                currentMode = OpenAiApiModeUi.RESPONSES,
            )
        assertNull(result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `https validation flags non-https and allows blank and https`() {
        assertEquals(
            "Use a URL that starts with https://.",
            baseUrlErrorText("http://proxy.example.test", baseUrlEnabled = true),
        )
        assertNull(baseUrlErrorText("https://proxy.example.test/v1", baseUrlEnabled = true))
        assertNull(baseUrlErrorText("", baseUrlEnabled = true))
        assertNull(baseUrlErrorText(null, baseUrlEnabled = true))
    }

    @Test
    fun `https validation stays off while the field is disabled`() {
        assertNull(baseUrlErrorText("http://proxy.example.test", baseUrlEnabled = false))
        assertNull(baseUrlErrorText("https://", baseUrlEnabled = false))
    }

    @Test
    fun `transition strips a suffix pasted over a longer selection`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://n.test/v1/chat/completions",
                currentMode = OpenAiApiModeUi.RESPONSES,
            )
        assertEquals("https://n.test/v1", result.baseUrl)
        assertEquals(OpenAiApiModeUi.CHAT_COMPLETIONS, result.openaiApiMode)
    }

    @Test
    fun `transition strips a suffix completed by typing`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://proxy.example.test/v1/responses",
                currentMode = OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1", result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `transition is idempotent on a stripped suffix`() {
        val once =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://proxy.example.test/v1/responses",
                currentMode = OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        val twice =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = once.baseUrl.orEmpty(),
                currentMode = once.openaiApiMode,
            )
        assertEquals(once, twice)
    }

    @Test
    fun `transition keeps a typed trailing slash for the next character`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://proxy.example.test/",
                currentMode = OpenAiApiModeUi.RESPONSES,
            )
        assertEquals("https://proxy.example.test/", result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `transition never strips a slash inserted by a multi-character swipe`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://proxy.example.test/v1/responsesXYZ",
                currentMode = OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1/responsesXYZ", result.baseUrl)
        assertEquals(OpenAiApiModeUi.CHAT_COMPLETIONS, result.openaiApiMode)
    }

    @Test
    fun `https validation requires a host and accepts an uppercase scheme`() {
        assertEquals("Use a URL that starts with https://.", baseUrlErrorText("https://", baseUrlEnabled = true))
        assertNull(baseUrlErrorText("HTTPS://proxy.example.test/v1", baseUrlEnabled = true))
    }

    @Test
    fun `openai toggles custom base url support only for openai and anthropic`() {
        assertEquals(true, ApiProviderUi.OPENAI.supportsByokCustomBaseUrl)
        assertEquals(true, ApiProviderUi.ANTHROPIC.supportsByokCustomBaseUrl)
        assertEquals(false, ApiProviderUi.GOOGLE.supportsByokCustomBaseUrl)
        assertEquals(false, ApiProviderUi.XAI.supportsByokCustomBaseUrl)
        assertEquals(true, ApiProviderUi.OPENAI.supportsOpenAiApiMode)
        assertEquals(false, ApiProviderUi.ANTHROPIC.supportsOpenAiApiMode)
        assertEquals(false, ApiProviderUi.GOOGLE.supportsOpenAiApiMode)
    }
}
