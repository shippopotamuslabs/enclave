package com.browntowndev.enclave.feature.chat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.components.WebSearchSourceRow
import com.browntowndev.enclave.feature.chat.components.assistantresponse.ArtifactCard
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponseActionRow
import com.browntowndev.enclave.feature.chat.components.assistantresponse.CompletedStepRow
import okio.Buffer
import java.io.ByteArrayOutputStream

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
                    badgeLabel = "PDF",
                    subtitle = "PDF • Library",
                    ctaLabel = "Open in Library",
                    libraryItemId = "1",
                    mimeType = "application/pdf",
                ),
            onClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCardPreviews Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardPreviewsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatArtifactCardPreviewsSample()
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCardPreviews Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardPreviewsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatArtifactCardPreviewsSample()
    }
}

/** ENC-1089/ENC-1278 fixture set: PDF/HTML/image assets, Office twin previews, MD excerpt. */
@Composable
private fun ChatArtifactCardPreviewsSample() {
    rememberPreviewImageLoader()
    Column(
        modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "pdf-1",
                    title = "Budget Report",
                    documentJson = "{}",
                    badgeLabel = "PDF",
                    subtitle = "PDF • Library",
                    ctaLabel = "Open in Library",
                    libraryItemId = "pdf-1",
                    previewUri = "file:///preview/pdf.png",
                    mimeType = "application/pdf",
                ),
            onClick = {},
        )
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "html-1",
                    title = "Living Dashboard",
                    documentJson = "{}",
                    badgeLabel = "HTML",
                    subtitle = "HTML • Library",
                    ctaLabel = "Open in Library",
                    libraryItemId = "html-1",
                    previewUri = "file:///preview/html.png",
                    mimeType = "text/html",
                    previewIcon = LibraryPreviewTileIcon.WEB,
                ),
            onClick = {},
        )
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "img-1",
                    title = "Sketch",
                    documentJson = "{}",
                    badgeLabel = "IMG",
                    subtitle = "IMG • Library",
                    ctaLabel = "Open in Library",
                    libraryItemId = "img-1",
                    previewUri = "file:///preview/img.png",
                    mimeType = "image/png",
                    previewIcon = LibraryPreviewTileIcon.IMAGE,
                ),
            onClick = {},
        )
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "docx-1",
                    title = "Contract Draft",
                    documentJson = "{}",
                    badgeLabel = "DOCX",
                    subtitle = "Document • Generated",
                    ctaLabel = "Open in Library",
                    libraryItemId = "docx-1",
                    previewUri = "file:///preview/docx.png",
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                ),
            onClick = {},
        )
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "xlsx-1",
                    title = "Forecast",
                    documentJson = "{}",
                    badgeLabel = "XLSX",
                    subtitle = "Document • Generated",
                    ctaLabel = "Open in Library",
                    libraryItemId = "xlsx-1",
                    previewUri = "file:///preview/xlsx.png",
                    mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                ),
            onClick = {},
        )
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "pptx-1",
                    title = "Quarterly Deck",
                    documentJson = "{}",
                    badgeLabel = "PPTX",
                    subtitle = "Document • Generated",
                    ctaLabel = "Open in Library",
                    libraryItemId = "pptx-1",
                    previewUri = "file:///preview/pptx.png",
                    mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                ),
            onClick = {},
        )
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "md-1",
                    title = "Release Notes",
                    documentJson = "{}",
                    badgeLabel = "MD",
                    subtitle = "MD • Library",
                    ctaLabel = "Open in Library",
                    libraryItemId = "md-1",
                    previewIcon = LibraryPreviewTileIcon.TEXT,
                    mimeType = "text/markdown",
                    excerpt = "Sync fixes and cache notes for files.",
                ),
            onClick = {},
        )
    }
}

/** Deterministic Coil loader for goldens: every file model gets the same solid PNG. */
@Composable
private fun rememberPreviewImageLoader() {
    val context = LocalContext.current
    val previousLoader = remember(context) { SingletonImageLoader.get(context) }
    DisposableEffect(context, previousLoader) {
        onDispose { SingletonImageLoader.setUnsafe(previousLoader) }
    }
    remember(context) {
        SingletonImageLoader.setUnsafe(
            ImageLoader
                .Builder(context)
                .components {
                    add(SolidPreviewFetcher.Factory)
                }.build(),
        )
    }
}

private object SolidPreviewFetcher {
    private val pngBytes: ByteArray by lazy { solidPngBytes() }

    object Factory : Fetcher.Factory<Uri> {
        override fun create(
            data: Uri,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher? {
            if (!data.scheme.equals("file", ignoreCase = true)) return null
            val bytes = pngBytes
            return Fetcher {
                SourceFetchResult(
                    source = ImageSource(Buffer().write(bytes), okio.FileSystem.SYSTEM),
                    mimeType = "image/png",
                    dataSource = DataSource.MEMORY,
                )
            }
        }
    }

    private fun solidPngBytes(): ByteArray {
        val bitmap = Bitmap.createBitmap(112, 152, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { color = android.graphics.Color.rgb(84, 96, 180) }
        canvas.drawRect(0f, 0f, 112f, 152f, paint)
        val stripe = Paint().apply { color = android.graphics.Color.rgb(220, 226, 255) }
        canvas.drawRect(14f, 20f, 98f, 34f, stripe)
        canvas.drawRect(14f, 46f, 82f, 56f, stripe)
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        return output.toByteArray()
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
