package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.settings.SearchProvider
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SearchSkillBottomSheetTest {
    @Test
    fun `shouldShowProviderSwitchAlert returns true when leaving Tavily with saved key`() {
        val state =
            SearchSkillEditorUiState(
                selectedProvider = SearchProviderUi.TAVILY,
                tavilyKeyPresent = true,
            )
        assertTrue(shouldShowProviderSwitchAlert(state))
    }

    @Test
    fun `shouldShowProviderSwitchAlert returns false when leaving Tavily without saved key`() {
        val state =
            SearchSkillEditorUiState(
                selectedProvider = SearchProviderUi.TAVILY,
                tavilyKeyPresent = false,
            )
        assertFalse(shouldShowProviderSwitchAlert(state))
    }

    @Test
    fun `shouldShowProviderSwitchAlert returns true when leaving Exa with saved key`() {
        val state =
            SearchSkillEditorUiState(
                selectedProvider = SearchProviderUi.EXA,
                exaKeyPresent = true,
            )
        assertTrue(shouldShowProviderSwitchAlert(state))
    }

    @Test
    fun `shouldShowProviderSwitchAlert returns false when leaving Exa without saved key`() {
        val state =
            SearchSkillEditorUiState(
                selectedProvider = SearchProviderUi.EXA,
                exaKeyPresent = false,
            )
        assertFalse(shouldShowProviderSwitchAlert(state))
    }
}
