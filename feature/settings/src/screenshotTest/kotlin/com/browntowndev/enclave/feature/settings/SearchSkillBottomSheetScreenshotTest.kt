package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * ENC-1154 goldens for the Search Skills sheet tabs: the override copy
 * ("Save your own key to override the provided one") on both tabs, and
 * the "Your override is active" badge shown only when a user key is
 * saved. Tab contents are staged via the shared `EnclaveStagedSheet`
 * harness (a live sheet records blank in the preview harness, ENC-443).
 */
@Composable
private fun WebSearchSample(keyPresent: Boolean) {
    EnclaveStagedSheet {
        WebSearchTabContent(
            WebSearchTabContentArgs(
                searchState =
                    SearchSkillEditorUiState(
                        enabled = true,
                        selectedProvider = SearchProviderUi.TAVILY,
                        tavilyKeyPresent = keyPresent,
                    ),
                onSearchEnabledChange = {},
                onSearchProviderChange = {},
                onTavilyApiKeyChange = {},
                onClearTavilyApiKey = {},
                onExaApiKeyChange = {},
                onClearExaApiKey = {},
                onSave = {},
                onDismiss = {},
            ),
        )
    }
}

@Composable
private fun XSearchSample(keyPresent: Boolean) {
    EnclaveStagedSheet {
        XSearchTabContent(
            XSearchTabContentArgs(
                xSearchState = XSearchEditorUiState(enabled = true, apiKeyPresent = keyPresent),
                onEnabledChange = {},
                onApiKeyChange = {},
                onClearApiKey = {},
                onSave = {},
                onDismiss = {},
            ),
        )
    }
}

@PreviewTest
@Preview(name = "SearchSkill Web NoKey Tonal Light", showBackground = true)
@Composable
fun SearchSkillWebNoKeyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { WebSearchSample(keyPresent = false) }
}

@PreviewTest
@Preview(name = "SearchSkill Web NoKey Tonal Dark", showBackground = true)
@Composable
fun SearchSkillWebNoKeyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { WebSearchSample(keyPresent = false) }
}

@PreviewTest
@Preview(name = "SearchSkill Web Override Tonal Light", showBackground = true)
@Composable
fun SearchSkillWebOverrideTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { WebSearchSample(keyPresent = true) }
}

@PreviewTest
@Preview(name = "SearchSkill Web Override Tonal Dark", showBackground = true)
@Composable
fun SearchSkillWebOverrideTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { WebSearchSample(keyPresent = true) }
}

@PreviewTest
@Preview(name = "SearchSkill X NoKey Tonal Light", showBackground = true)
@Composable
fun SearchSkillXNoKeyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { XSearchSample(keyPresent = false) }
}

@PreviewTest
@Preview(name = "SearchSkill X NoKey Tonal Dark", showBackground = true)
@Composable
fun SearchSkillXNoKeyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { XSearchSample(keyPresent = false) }
}

@PreviewTest
@Preview(name = "SearchSkill X Override Tonal Light", showBackground = true)
@Composable
fun SearchSkillXOverrideTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { XSearchSample(keyPresent = true) }
}

@PreviewTest
@Preview(name = "SearchSkill X Override Tonal Dark", showBackground = true)
@Composable
fun SearchSkillXOverrideTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { XSearchSample(keyPresent = true) }
}
