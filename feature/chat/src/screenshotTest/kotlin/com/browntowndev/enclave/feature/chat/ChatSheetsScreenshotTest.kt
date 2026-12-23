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
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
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
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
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

@Composable
private fun ModelOverrideSheetWithProvidedSample() {
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Other",
            localAssets = listOf(ModelOverrideLocalSample),
            apiAssets = listOf(ModelOverrideApiSample),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets =
                listOf(
                    ProvidedModelAssetUi(
                        modelId = "openai/gpt-5",
                        displayName = "OpenAI: GPT-5",
                        isMultimodal = true,
                    ),
                    ProvidedModelAssetUi(
                        modelId = "anthropic/claude-sonnet-4.5",
                        displayName = "Anthropic: Claude Sonnet 4.5",
                        isMultimodal = true,
                    ),
                ),
            selectedProvidedModelId = "openai/gpt-5",
            // Show the Provided tab content (incl. the
            // partner-infrastructure line) in goldens.
            initialTab = AssignmentSelectionTab.Provided,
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
            localAssets = listOf(ModelOverrideLocalSample),
            apiAssets = listOf(ModelOverrideApiSample),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets = emptyList(),
            selectedProvidedModelId = null,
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
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ShareSheet Tonal Dark", showBackground = true)
@Composable
fun ShareSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ShareSheet Neo Light", showBackground = true)
@Composable
fun ShareSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ShareSheet Neo Dark", showBackground = true)
@Composable
fun ShareSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ShareSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Tonal Light", showBackground = true)
@Composable
fun ChatStatsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Tonal Dark", showBackground = true)
@Composable
fun ChatStatsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Neo Light", showBackground = true)
@Composable
fun ChatStatsSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ChatStatsSheet Neo Dark", showBackground = true)
@Composable
fun ChatStatsSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ChatStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Tonal Light", showBackground = true)
@Composable
fun ResponseStatsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Tonal Dark", showBackground = true)
@Composable
fun ResponseStatsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Neo Light", showBackground = true)
@Composable
fun ResponseStatsSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "ResponseStatsSheet Neo Dark", showBackground = true)
@Composable
fun ResponseStatsSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ResponseStatsSheetSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Tonal Light", showBackground = true)
@Composable
fun OverflowMenuTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Tonal Dark", showBackground = true)
@Composable
fun OverflowMenuTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Neo Light", showBackground = true)
@Composable
fun OverflowMenuNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "OverflowMenu Neo Dark", showBackground = true)
@Composable
fun OverflowMenuNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { OverflowMenuSample() }
}

@PreviewTest
@Preview(name = "ChatTopBarOverflowMenu Tonal Light", showBackground = true)
@Composable
fun ChatTopBarOverflowMenuTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ChatTopBarOverflowMenuSample() }
}

@PreviewTest
@Preview(name = "ChatTopBarOverflowMenu Tonal Dark", showBackground = true)
@Composable
fun ChatTopBarOverflowMenuTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ChatTopBarOverflowMenuSample() }
}

@PreviewTest
@Preview(name = "ChatTopBarOverflowMenu Neo Light", showBackground = true)
@Composable
fun ChatTopBarOverflowMenuNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ChatTopBarOverflowMenuSample() }
}

@PreviewTest
@Preview(name = "ChatTopBarOverflowMenu Neo Dark", showBackground = true)
@Composable
fun ChatTopBarOverflowMenuNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ChatTopBarOverflowMenuSample() }
}

@PreviewTest
@Preview(name = "EmptyState Tonal Light", showBackground = true)
@Composable
fun EmptyStateTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { EmptyStateSample() }
}

@PreviewTest
@Preview(name = "EmptyState Tonal Dark", showBackground = true)
@Composable
fun EmptyStateTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { EmptyStateSample() }
}

@PreviewTest
@Preview(name = "EmptyState Neo Light", showBackground = true)
@Composable
fun EmptyStateNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { EmptyStateSample() }
}

@PreviewTest
@Preview(name = "EmptyState Neo Dark", showBackground = true)
@Composable
fun EmptyStateNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { EmptyStateSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithProvided Tonal Light", showBackground = true)
@Composable
fun ModelOverrideWithProvidedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ModelOverrideSheetWithProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithProvided Tonal Dark", showBackground = true)
@Composable
fun ModelOverrideWithProvidedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ModelOverrideSheetWithProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithProvided Neo Light", showBackground = true)
@Composable
fun ModelOverrideWithProvidedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ModelOverrideSheetWithProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithProvided Neo Dark", showBackground = true)
@Composable
fun ModelOverrideWithProvidedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ModelOverrideSheetWithProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithoutProvided Tonal Light", showBackground = true)
@Composable
fun ModelOverrideWithoutProvidedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ModelOverrideSheetWithoutProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithoutProvided Tonal Dark", showBackground = true)
@Composable
fun ModelOverrideWithoutProvidedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ModelOverrideSheetWithoutProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithoutProvided Neo Light", showBackground = true)
@Composable
fun ModelOverrideWithoutProvidedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ModelOverrideSheetWithoutProvidedSample() }
}

@PreviewTest
@Preview(name = "ModelOverrideWithoutProvided Neo Dark", showBackground = true)
@Composable
fun ModelOverrideWithoutProvidedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ModelOverrideSheetWithoutProvidedSample() }
}
