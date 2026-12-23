package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.components.WebSearchSourceRow
import com.browntowndev.enclave.feature.chat.components.assistantresponse.ArtifactCard
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponseActionRow
import com.browntowndev.enclave.feature.chat.components.assistantresponse.CompletedStepRow

/** Both-family goldens for migrated chat card/row surfaces (ENC-419). */
@PreviewTest
@Preview(name = "ChatStepRow Tonal Light", showBackground = true)
@Composable
fun ChatStepRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatStepRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatStepRow Tonal Dark", showBackground = true)
@Composable
fun ChatStepRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatStepRowSample()
    }
}

@Composable
private fun ChatStepRowSample() {
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp)) {
        CompletedStepRow(
            stepName = "Draft 1",
            stepOutput = "Sample council step output for preview.",
            indicatorState = IndicatorState.Complete(thinkingData = null),
            onClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCard Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatArtifactCardSample()
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCard Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatArtifactCardSample()
    }
}

@Composable
private fun ChatArtifactCardSample() {
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp)) {
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "1",
                    title = "Quarterly Plan",
                    documentJson = "{}",
                    badgeLabel = "DOC",
                    subtitle = "Available in Studio",
                    ctaLabel = "Open in Studio",
                ),
            onClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "ChatWebSearchRow Tonal Light", showBackground = true)
@Composable
fun ChatWebSearchRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatWebSearchRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatWebSearchRow Tonal Dark", showBackground = true)
@Composable
fun ChatWebSearchRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatWebSearchRowSample()
    }
}

@Composable
private fun ChatWebSearchRowSample() {
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp)) {
        WebSearchSourceRow(
            source =
                WebSearchSourceUi(
                    title = "Compose Screenshot Testing",
                    url = "https://developer.android.com/studio/preview/compose-screenshot-tests",
                    content = "Preview screenshot tests render both theme families.",
                    extracted = true,
                ),
            onClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "AssistantResponseActionRow Tonal Light", showBackground = true)
@Composable
fun AssistantResponseActionRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        AssistantResponseActionRowSample()
    }
}

@PreviewTest
@Preview(name = "AssistantResponseActionRow Tonal Dark", showBackground = true)
@Composable
fun AssistantResponseActionRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        AssistantResponseActionRowSample()
    }
}

@Composable
private fun AssistantResponseActionRowSample() {
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(start = 16.dp)) {
        AssistantResponseActionRow(
            message =
                ChatMessage(
                    id = "m-1",
                    chatId = "c-1",
                    role = MessageRole.Assistant,
                    content = ContentUi(text = "Sample response text"),
                    formattedTimestamp = "10:32 AM",
                    indicatorState = IndicatorState.Complete(thinkingData = null),
                    webSearchSources =
                        listOf(
                            WebSearchSourceUi(
                                title = "Example Source",
                                url = "https://example.com",
                                content = "Snippet",
                                extracted = true,
                            ),
                        ),
                ),
            contentText = "Sample response text",
            isComplete = true,
            hasTtsProviderAssigned = true,
            isPlayingTts = false,
            isLoadingTts = false,
            isPausedTts = false,
            onPlayAudio = {},
            onPauseAudio = {},
            onShareClick = {},
            onShowSources = {},
            onStatsClick = {},
        )
    }
}
