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
            normalizeBaseUrlInput(
                ApiProviderUi.OPENAI,
                "https://proxy.example.test/v1/responses",
                OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1", result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `pasted chat completions suffix strips and selects chat completions`() {
        val result =
            normalizeBaseUrlInput(
                ApiProviderUi.OPENAI,
                "https://proxy.example.test/v1/chat/completions",
                OpenAiApiModeUi.RESPONSES,
            )
        assertEquals("https://proxy.example.test/v1", result.baseUrl)
        assertEquals(OpenAiApiModeUi.CHAT_COMPLETIONS, result.openaiApiMode)
    }

    @Test
    fun `trailing slash trims after suffix strip`() {
        val result =
            normalizeBaseUrlInput(
                ApiProviderUi.OPENAI,
                "https://proxy.example.test/v1/responses/",
                OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1", result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `non-openai provider keeps suffix and mode`() {
        val result =
            normalizeBaseUrlInput(
                ApiProviderUi.ANTHROPIC,
                "https://proxy.example.test/v1/responses/",
                OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1/responses", result.baseUrl)
        assertEquals(OpenAiApiModeUi.CHAT_COMPLETIONS, result.openaiApiMode)
    }

    @Test
    fun `blank input normalizes to null`() {
        val result = normalizeBaseUrlInput(ApiProviderUi.OPENAI, "  ", OpenAiApiModeUi.RESPONSES)
        assertNull(result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `https validation flags non-https and allows blank and https`() {
        assertEquals("Use a URL that starts with https://.", baseUrlErrorText("http://proxy.example.test"))
        assertNull(baseUrlErrorText("https://proxy.example.test/v1"))
        assertNull(baseUrlErrorText(""))
        assertNull(baseUrlErrorText(null))
    }

    @Test
    fun `transition strips a suffix pasted over a longer selection`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://n.test/v1/chat/completions",
                previousBaseUrl = "https://a-much-longer-old-host.example.test/some/long/path/v1",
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
                previousBaseUrl = "https://proxy.example.test/v1/response",
                currentMode = OpenAiApiModeUi.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1", result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `transition keeps a typed trailing slash for the next character`() {
        val result =
            baseUrlInputTransition(
                provider = ApiProviderUi.OPENAI,
                raw = "https://proxy.example.test/",
                previousBaseUrl = "https://proxy.example.test",
                currentMode = OpenAiApiModeUi.RESPONSES,
            )
        assertEquals("https://proxy.example.test/", result.baseUrl)
        assertEquals(OpenAiApiModeUi.RESPONSES, result.openaiApiMode)
    }

    @Test
    fun `https validation requires a host and accepts an uppercase scheme`() {
        assertEquals("Use a URL that starts with https://.", baseUrlErrorText("https://"))
        assertNull(baseUrlErrorText("HTTPS://proxy.example.test/v1"))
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
