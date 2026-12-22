package com.browntowndev.enclave.feature.chat.components.detailbottomsheet

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.markdown.StreamableMarkdownText
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailBottomSheet(
    config: DetailBottomSheetConfig,
    elapsedSeconds: Int = 0,
) {
    if (!config.isVisible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uriHandler = LocalUriHandler.current

    val displayDuration =
        when (config) {
            is DetailBottomSheetConfig.Thinking -> {
                thinkingSheetDisplayDuration(
                    isStreaming = config.isStreaming,
                    durationSeconds = config.durationSeconds,
                    elapsedSeconds = elapsedSeconds,
                )
            }
            else -> 0L
        }

    EnclaveModalBottomSheet(
        onDismissRequest = config.onDismiss,
        sheetState = sheetState,
    ) {
        val title =
            when (config) {
                is DetailBottomSheetConfig.Thinking -> {
                    thinkingSheetHeaderTitle(
                        isStreaming = config.isStreaming,
                        durationSeconds = displayDuration,
                    )
                }
                is DetailBottomSheetConfig.StepCompletion -> {
                    "${config.stepName} Results"
                }
                is DetailBottomSheetConfig.Sources -> {
                    "Sources"
                }
            }

        EnclaveSheetHeader(
            title = title,
            onDismiss = config.onDismiss,
        )

        Spacer(modifier = Modifier.height(16.dp))

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
        ) {
            item {
                DetailBottomSheetBody(
                    config = config,
                    onSourceClick = { url -> uriHandler.openUri(url) },
                )
            }
        }
    }
}

@Composable
private fun DetailBottomSheetBody(
    config: DetailBottomSheetConfig,
    onSourceClick: (String) -> Unit,
) {
    when (config) {
        is DetailBottomSheetConfig.Thinking -> {
            if (config.content.isNotBlank()) {
                StreamableMarkdownText(
                    modifier = Modifier.fillMaxWidth(),
                    markdown = config.content,
                    isStreaming = config.isStreaming,
                    enableScroll = false,
                )
            } else {
                Text(
                    text = "No thinking content available",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        is DetailBottomSheetConfig.StepCompletion -> {
            StreamableMarkdownText(
                modifier = Modifier.fillMaxWidth(),
                markdown = config.content,
                isStreaming = config.isStreaming,
                enableScroll = false,
            )
        }
        is DetailBottomSheetConfig.Sources -> {
            DetailBottomSheetSourcesContent(
                sources = config.sources,
                onSourceClick = onSourceClick,
            )
        }
    }
}

/**
 * Requests the screen-level [DetailBottomSheet] via [LocalDetailBottomSheetController].
 * Safe to call from list rows; does not compose a sheet in place.
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun ThinkingDetailsBottomSheet(
    isVisible: Boolean,
    onDismiss: () -> Unit,
    thinkingDurationSeconds: Long,
    thinkingRaw: String,
    elapsedSeconds: Int = 0,
    isStreaming: Boolean = false,
    isPreview: Boolean = false,
) {
    val controller = rememberDetailBottomSheetController(usePreviewStub = isPreview)

    SideEffect {
        if (!isVisible) return@SideEffect
        controller.update(
            DetailBottomSheetConfig.Thinking(
                isVisible = true,
                content = thinkingRaw,
                durationSeconds = thinkingDurationSeconds,
                onDismiss = onDismiss,
                isStreaming = isStreaming,
            ),
            elapsedSeconds = elapsedSeconds,
        )
    }

    LaunchedEffect(elapsedSeconds, isVisible) {
        if (isVisible) {
            controller.updateElapsed(elapsedSeconds)
        }
    }
}
