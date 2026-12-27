package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentPickerChrome
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionTab
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.components.ShareBottomSheetContent
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponseMenuContent
import com.browntowndev.enclave.feature.chat.components.messagelist.MessageListEmptyState
import com.browntowndev.enclave.feature.chat.stats.ChatStatsSheetContent
import com.browntowndev.enclave.feature.chat.stats.ChatStatsSheetUiState
import com.browntowndev.enclave.feature.chat.stats.ModelBreakdownRowUi
import com.browntowndev.enclave.feature.chat.stats.ProviderBreakdownRowUi
import com.browntowndev.enclave.feature.chat.stats.ResponseMetricRowUi
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsSheetContent
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsSheetUiState
import com.browntowndev.enclave.feature.chat.stats.SummaryMetricRowUi

/**
 * Both-family goldens for the ENC-444 chat sheet/menu/empty-state spec pass.
 *
 * Sheet samples are staged via the shared `EnclaveStagedSheet` harness
 * (:core:presentation:ui testFixtures, ENC-444), not live `EnclaveModalBottomSheet`s:
 * the preview harness captures a live sheet before its enter animation
 * settles (ENC-443 verified: live-sheet goldens recorded blank in all
 * four combos). Menu samples stage the production menu content
 * composables on the canonical `enclaveMenuSurface` chrome; the empty
 * state is live.
 */

@Composable
private fun ShareSheetSample() {
    EnclaveStagedSheet {
        ShareBottomSheetContent(
            shareState = ShareState.ShowingSheet,
            onShareTurn = {},
            onShareFullChat = {},
        )
    }
}

private val ChatStatsSampleState =
    ChatStatsSheetUiState(
        isVisible = true,
        title = "Chat statistics",
        summaryRows =
            listOf(
                SummaryMetricRowUi(label = "Messages", value = "12"),
                SummaryMetricRowUi(label = "Output tokens", value = "3,402"),
            ),
        providerBreakdownRows =
            listOf(
                ProviderBreakdownRowUi(
                    label = "On-device",
                    costLabel = "$0.00",
                    turnCount = 8,
                    requestCount = 8,
                ),
            ),
        modelBreakdownRows =
            listOf(
                ModelBreakdownRowUi(
                    label = "Gemma 4 E4B",
                    costLabel = "—",
                    outputTokens = 2140,
                ),
            ),
    )

@Composable
private fun ChatStatsSheetSample() {
    EnclaveStagedSheet {
        EnclaveSheetHeader(title = ChatStatsSampleState.title, onDismiss = {})
        ChatStatsSheetContent(state = ChatStatsSampleState)
    }
}

private val ResponseStatsSampleState =
    ResponseStatsSheetUiState(
        isVisible = true,
        title = "Response statistics",
        providerLabel = "On-device",
        modelLabel = "Gemma 4 E4B",
        metricRows =
            listOf(
                ResponseMetricRowUi(label = "Latency", value = "1.2s"),
                ResponseMetricRowUi(label = "Output tokens", value = "214"),
                ResponseMetricRowUi(label = "Input tokens", value = "1,102"),
            ),
    )

@Composable
private fun ResponseStatsSheetSample() {
    EnclaveStagedSheet {
        EnclaveSheetHeader(
            title = ResponseStatsSampleState.title,
            subtitle = "On-device · Gemma 4 E4B",
            onDismiss = {},
        )
        ResponseStatsSheetContent(state = ResponseStatsSampleState)
    }
}

@Composable
private fun OverflowMenuSample() {
    // Staged, not a live popup: a live expanded DropdownMenu records as a
    // blank, mispositioned popup in the preview harness (verified — the
    // first recording showed an empty white box). The staging uses the
    // canonical enclaveMenuSurface chrome and the production
    // AssistantResponseMenuContent items (ENC-444).
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .width(260.dp)
                    .enclaveMenuSurface()
                    .padding(vertical = 8.dp),
        ) {
            AssistantResponseMenuContent(onStatsClick = {})
        }
    }
}

@Composable
private fun OverflowMenuWithSourcesSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .width(260.dp)
                    .enclaveMenuSurface()
                    .padding(vertical = 8.dp),
        ) {
            AssistantResponseMenuContent(onStatsClick = {}, onShowSources = {})
        }
    }
}

@Composable
private fun ChatTopBarOverflowMenuSample() {
    // Staged the same way as OverflowMenuSample, with the production
    // ChatTopBarOverflowMenuContent items (ENC-444).
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .width(260.dp)
                    .enclaveMenuSurface()
                    .padding(vertical = 8.dp),
        ) {
            ChatTopBarOverflowMenuContent(onNewChatClick = {}, onViewChatStatsClick = {})
        }
    }
}

private val ModelOverrideLocalSample =
    LocalModelAssetUi(
        metadataId = "local-1",
        huggingFaceModelName = "huggingface/Qwen-3-8B",
        friendlyName = "Qwen 3 8B",
        providerName = "HuggingFace",
        format = "GGUF",
        remoteFileName = "qwen-3-8b.gguf",
        sizeInBytes = 42L,
        configurations = listOf(LocalModelConfigUi(id = "cfg-1", displayName = "Fast Preset")),
    )

private val ModelOverrideLocalSecondSample =
    LocalModelAssetUi(
        metadataId = "local-2",
        huggingFaceModelName = "huggingface/Llama-3.2-3B",
        friendlyName = "Llama 3.2 3B",
        providerName = "HuggingFace",
        format = "GGUF",
        remoteFileName = "llama-3.2-3b.gguf",
        sizeInBytes = 24L,
        configurations = listOf(LocalModelConfigUi(id = "cfg-2", displayName = "Balanced Preset")),
    )

private val ModelOverrideApiSample =
    ApiModelAssetUi(
        credentialsId = "cred-1",
        displayName = "OpenRouter",
        provider = ApiProviderUi.OPENROUTER,
        baseUrl = null,
        credentialAlias = "openrouter",
        configurations =
            listOf(
                ApiModelConfigUi(
                    id = "api-cfg-1",
                    credentialsId = "cred-1",
                    modelId = "anthropic/claude-3.5-sonnet",
                ),
            ),
    )

private val ModelOverrideApiSecondSample =
    ApiModelAssetUi(
        credentialsId = "cred-2",
        displayName = "OpenAI Direct",
        provider = ApiProviderUi.OPENAI,
        baseUrl = null,
        credentialAlias = "openai",
        configurations =
            listOf(
                ApiModelConfigUi(
                    id = "api-cfg-2",
                    credentialsId = "cred-2",
                    modelId = "gpt-4.1",
                ),
            ),
    )

private val ModelOverrideProvidedSamples =
    listOf(
        ProvidedModelAssetUi(
            modelId = "openai/gpt-5",
            displayName = "OpenAI: GPT-5",
            isMultimodal = true,
            contextLength = 400000,
            promptUsdPerMillion = 1.25,
            completionUsdPerMillion = 10.0,
            supportsReasoning = true,
        ),
        ProvidedModelAssetUi(
            modelId = "anthropic/claude-sonnet-4.5",
            displayName = "Anthropic: Claude Sonnet 4.5",
            isMultimodal = true,
        ),
    )

@Composable
private fun ModelOverrideSheetWithProvidedSample() {
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Other",
            headerTitle = "Choose Model",
            localAssets = listOf(ModelOverrideLocalSample),
            apiAssets = listOf(ModelOverrideApiSample),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets = ModelOverrideProvidedSamples,
            initialSelection = AssignmentSelection.Provided("openai/gpt-5"),
            // Show the Provided tab content (incl. the
            // partner-infrastructure line) in goldens.
            initialTab = AssignmentSelectionTab.Provided,
            chrome = AssignmentPickerChrome.Chat,
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Composable
private fun ModelOverrideSheetWithApiSample() {
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Other",
            headerTitle = "Choose Model",
            localAssets = listOf(ModelOverrideLocalSample),
            apiAssets = listOf(ModelOverrideApiSample, ModelOverrideApiSecondSample),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets = ModelOverrideProvidedSamples,
            initialSelection = AssignmentSelection.Api("api-cfg-1"),
            initialTab = AssignmentSelectionTab.Api,
            chrome = AssignmentPickerChrome.Chat,
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Composable
private fun ModelOverrideSheetWithLocalSample() {
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Other",
            headerTitle = "Choose Model",
            localAssets = listOf(ModelOverrideLocalSample, ModelOverrideLocalSecondSample),
            apiAssets = listOf(ModelOverrideApiSample),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets = ModelOverrideProvidedSamples,
            initialSelection = AssignmentSelection.Local("cfg-1"),
            initialTab = AssignmentSelectionTab.Local,
            chrome = AssignmentPickerChrome.Chat,
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Composable
private fun ModelOverrideSheetWithoutProvidedSample() {
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Other",
            headerTitle = "Choose Model",
            localAssets = listOf(ModelOverrideLocalSample),
            apiAssets = listOf(ModelOverrideApiSample),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets = emptyList(),
            selectedProvidedModelId = null,
            chrome = AssignmentPickerChrome.Chat,
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Composable
private fun EmptyStateSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .height(480.dp)
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        MessageListEmptyState()
    }
}

@PreviewTest
@Preview(name = "ShareSheet Tonal Light", showBackground = true)
@Composable
fun ShareSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ShareSheet Tonal Dark", showBackground = true)
@Composable
fun ShareSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Tonal Light", showBackground = true)
@Composable
fun ChatStatsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Tonal Dark", showBackground = true)
@Composable
fun ChatStatsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Tonal Light", showBackground = true)
@Composable
fun ResponseStatsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Tonal Dark", showBackground = true)
@Composable
fun ResponseStatsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Tonal Light", showBackground = true)
@Composable
fun OverflowMenuTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Tonal Dark", showBackground = true)
@Composable
fun OverflowMenuTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "OverflowMenuWithSources Tonal Light", showBackground = true)
@Composable
fun OverflowMenuWithSourcesTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { OverflowMenuWithSourcesSample() }
}

@PreviewTest
@Preview(name = "OverflowMenuWithSources Tonal Dark", showBackground = true)
@Composable
fun OverflowMenuWithSourcesTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { OverflowMenuWithSourcesSample() }
}

@PreviewTest
@Preview(name = "ChatTopBarOverflowMenu Tonal Light", showBackground = true)
@Composable
fun ChatTopBarOverflowMenuTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatTopBarOverflowMenuSample() }
}

@PreviewTest
@Preview(name = "ChatTopBarOverflowMenu Tonal Dark", showBackground = true)
@Composable
fun ChatTopBarOverflowMenuTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatTopBarOverflowMenuSample() }
}

@PreviewTest
@Preview(name = "EmptyState Tonal Light", showBackground = true)
@Composable
fun EmptyStateTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { EmptyStateSample() }
}

@PreviewTest
@Preview(name = "EmptyState Tonal Dark", showBackground = true)
@Composable
fun EmptyStateTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { EmptyStateSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithProvided Tonal Light", showBackground = true)
@Composable
fun ModelOverrideWithProvidedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ModelOverrideSheetWithProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithProvided Tonal Dark", showBackground = true)
@Composable
fun ModelOverrideWithProvidedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ModelOverrideSheetWithProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithoutProvided Tonal Light", showBackground = true)
@Composable
fun ModelOverrideWithoutProvidedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ModelOverrideSheetWithoutProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithoutProvided Tonal Dark", showBackground = true)
@Composable
fun ModelOverrideWithoutProvidedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ModelOverrideSheetWithoutProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithApi Tonal Light", showBackground = true)
@Composable
fun ModelOverrideWithApiTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ModelOverrideSheetWithApiSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithApi Tonal Dark", showBackground = true)
@Composable
fun ModelOverrideWithApiTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ModelOverrideSheetWithApiSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithLocal Tonal Light", showBackground = true)
@Composable
fun ModelOverrideWithLocalTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ModelOverrideSheetWithLocalSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithLocal Tonal Dark", showBackground = true)
@Composable
fun ModelOverrideWithLocalTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ModelOverrideSheetWithLocalSample() }
}

