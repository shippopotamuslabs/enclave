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
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.chat.components.WebSearchSourceRow
import com.browntowndev.enclave.feature.chat.components.assistantresponse.ArtifactCard
import com.browntowndev.enclave.feature.chat.components.assistantresponse.CompletedStepRow

/** Both-family goldens for migrated chat card/row surfaces (ENC-419). */
@PreviewTest
@Preview(name = "ChatStepRow Tonal Light", showBackground = true)
@Composable
fun ChatStepRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatStepRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatStepRow Tonal Dark", showBackground = true)
@Composable
fun ChatStepRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatStepRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatStepRow Neo Light", showBackground = true)
@Composable
fun ChatStepRowNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatStepRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatStepRow Neo Dark", showBackground = true)
@Composable
fun ChatStepRowNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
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
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatArtifactCardSample()
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCard Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatArtifactCardSample()
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCard Neo Light", showBackground = true)
@Composable
fun ChatArtifactCardNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatArtifactCardSample()
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCard Neo Dark", showBackground = true)
@Composable
fun ChatArtifactCardNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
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
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatWebSearchRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatWebSearchRow Tonal Dark", showBackground = true)
@Composable
fun ChatWebSearchRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatWebSearchRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatWebSearchRow Neo Light", showBackground = true)
@Composable
fun ChatWebSearchRowNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatWebSearchRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatWebSearchRow Neo Dark", showBackground = true)
@Composable
fun ChatWebSearchRowNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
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
