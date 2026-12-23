package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

/**
 * Characterization pin for the shared API-preset scalar defaults (ENC-942):
 * the application-layer [ApiPresetDraft] and the presentation mirror
 * [ApiModelConfigUi] must keep identical defaults for every shared field,
 * with the pre-dedupe values unchanged.
 */
class ApiPresetConfigDefaultsTest {
    @Test
    fun sharedScalarDefaultsMatchBetweenDraftAndUi() {
        val draft = ApiPresetDraft()
        val ui = ApiModelConfigUi()

        assertEquals(draft.modelId, ui.modelId)
        assertEquals(draft.isMultimodal, ui.isMultimodal)
        assertEquals(draft.displayName, ui.displayName)
        assertEquals(draft.maxTokens, ui.maxTokens)
        assertEquals(draft.contextWindow, ui.contextWindow)
        assertEquals(draft.temperature, ui.temperature)
        assertEquals(draft.topP, ui.topP)
        assertEquals(draft.topK, ui.topK)
        assertEquals(draft.minP, ui.minP)
        assertEquals(draft.frequencyPenalty, ui.frequencyPenalty)
        assertEquals(draft.presencePenalty, ui.presencePenalty)
        assertEquals(draft.maxTokensDisabled, ui.maxTokensDisabled)
        assertEquals(draft.temperatureDisabled, ui.temperatureDisabled)
        assertEquals(draft.topPDisabled, ui.topPDisabled)
        assertEquals(draft.topKDisabled, ui.topKDisabled)
        assertEquals(draft.minPDisabled, ui.minPDisabled)
        assertEquals(draft.frequencyPenaltyDisabled, ui.frequencyPenaltyDisabled)
        assertEquals(draft.presencePenaltyDisabled, ui.presencePenaltyDisabled)
        assertEquals(draft.systemPrompt, ui.systemPrompt)
        assertEquals(draft.includeReasoningContentOnRequest, ui.includeReasoningContentOnRequest)
    }

    @Test
    fun sharedScalarDefaultsKeepPreDedupeValues() {
        val ui = ApiModelConfigUi()

        assertEquals("4096", ui.maxTokens)
        assertEquals("4096", ui.contextWindow)
        assertEquals(0.7, ui.temperature)
        assertEquals(0.95, ui.topP)
        assertEquals("40", ui.topK)
        assertEquals(0.05, ui.minP)
        assertEquals(0.0, ui.frequencyPenalty)
        assertEquals(0.0, ui.presencePenalty)
    }

    @Test
    fun uiOnlyDefaultsUnchanged() {
        val ui = ApiModelConfigUi()

        assertFalse(ui.thinkingEnabled)
        assertFalse(ui.isFreshPreset)
        assertEquals("", ui.promptPriceUsdPerMillion)
        assertEquals("", ui.completionPriceUsdPerMillion)
        assertEquals("", ui.cachedPromptPriceUsdPerMillion)
    }
}
