package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.core.ui.util.rememberCopyToClipboard

private val ActionIconButtonSize = 32.dp
private val ActionIconSize = 18.dp

// ENC-943 (LongParameterList, 12 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun AssistantResponseActionRow(
    message: ChatMessage,
    contentText: String,
    isComplete: Boolean,
    hasTtsProviderAssigned: Boolean,
    isPlayingTts: Boolean,
    isLoadingTts: Boolean,
    isPausedTts: Boolean,
    onPlayAudio: (String) -> Unit,
    onPauseAudio: () -> Unit,
    onShareClick: (String) -> Unit,
    onShowSources: () -> Unit,
    onStatsClick: (String) -> Unit = {},
) {
    val copyToClipboard = rememberCopyToClipboard("Enclave Response")

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(end = 16.dp, top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (isComplete) {
            AssistantResponseActions(
                assistantResponseActionsArgs = AssistantResponseActionsArgs(
                    messageId = message.id,
                    contentText = contentText,
                    showSources = message.webSearchSources.isNotEmpty(),
                    hasTtsProviderAssigned = hasTtsProviderAssigned,
                    isPlayingTts = isPlayingTts,
                    isLoadingTts = isLoadingTts,
                    isPausedTts = isPausedTts,
                    onCopy = { copyToClipboard(contentText) },
                    onPlayAudio = onPlayAudio,
                    onPauseAudio = onPauseAudio,
                    onShareClick = onShareClick,
                    onShowSources = onShowSources,
                    onStatsClick = onStatsClick,
                ),
            )
        } else {
            Spacer(modifier = Modifier.size(ActionIconButtonSize))
        }

        if (isComplete && message.formattedTimestamp.isNotBlank()) {
            Text(
                text = message.formattedTimestamp,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

private data class AssistantResponseActionsArgs(
    val messageId: String,
    val contentText: String,
    val showSources: Boolean,
    val hasTtsProviderAssigned: Boolean,
    val isPlayingTts: Boolean,
    val isLoadingTts: Boolean,
    val isPausedTts: Boolean,
    val onCopy: () -> Unit,
    val onPlayAudio: (String) -> Unit,
    val onPauseAudio: () -> Unit,
    val onShareClick: (String) -> Unit,
    val onShowSources: () -> Unit,
    val onStatsClick: (String) -> Unit,
)

@Composable
private fun AssistantResponseActions(
    assistantResponseActionsArgs: AssistantResponseActionsArgs,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        EnclaveSecondaryIconButton(
            onClick = { assistantResponseActionsArgs.onShareClick(assistantResponseActionsArgs.messageId) },
            icon = Icons.Default.Share,
            contentDescription = "Share",
            size = ActionIconButtonSize,
            iconTint = EnclaveThemeAccessor.colors.textMuted.copy(alpha = 0.7f),
        )

        EnclaveSecondaryIconButton(
            onClick = assistantResponseActionsArgs.onCopy,
            icon = Icons.Filled.ContentCopy,
            contentDescription = "Copy response",
            size = ActionIconButtonSize,
            iconTint = EnclaveThemeAccessor.colors.textMuted,
        )

        if (assistantResponseActionsArgs.hasTtsProviderAssigned) {
            TtsPlaybackActionButton(
                ttsPlaybackActionButtonArgs = TtsPlaybackActionButtonArgs(
                    contentText = assistantResponseActionsArgs.contentText,
                    isPlayingTts = assistantResponseActionsArgs.isPlayingTts,
                    isLoadingTts = assistantResponseActionsArgs.isLoadingTts,
                    isPausedTts = assistantResponseActionsArgs.isPausedTts,
                    onPlayAudio = assistantResponseActionsArgs.onPlayAudio,
                    onPauseAudio = assistantResponseActionsArgs.onPauseAudio,
                ),
            )
        }

        if (assistantResponseActionsArgs.showSources) {
            SourcesChip(onShowSources = assistantResponseActionsArgs.onShowSources)
        }

        OverflowActionsMenu(
            messageId = assistantResponseActionsArgs.messageId,
            onStatsClick = assistantResponseActionsArgs.onStatsClick,
        )
    }
}

private data class TtsPlaybackActionButtonArgs(
    val contentText: String,
    val isPlayingTts: Boolean,
    val isLoadingTts: Boolean,
    val isPausedTts: Boolean,
    val onPlayAudio: (String) -> Unit,
    val onPauseAudio: () -> Unit,
)

@Composable
private fun TtsPlaybackActionButton(
    ttsPlaybackActionButtonArgs: TtsPlaybackActionButtonArgs,
) {
    when {
        ttsPlaybackActionButtonArgs.isLoadingTts -> {
            Box(
                modifier = Modifier.size(ActionIconButtonSize),
                contentAlignment = Alignment.Center,
            ) {
                EnclaveCircularProgressIndicator(
                    modifier = Modifier.size(ActionIconSize),
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
        ttsPlaybackActionButtonArgs.isPlayingTts -> {
            EnclaveSecondaryIconButton(
                onClick = ttsPlaybackActionButtonArgs.onPauseAudio,
                icon = Icons.Filled.Pause,
                contentDescription = "Pause audio",
                size = ActionIconButtonSize,
                iconTint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        ttsPlaybackActionButtonArgs.isPausedTts -> {
            EnclaveSecondaryIconButton(
                onClick = { ttsPlaybackActionButtonArgs.onPlayAudio(ttsPlaybackActionButtonArgs.contentText) },
                icon = Icons.Filled.PlayArrow,
                contentDescription = "Resume audio",
                size = ActionIconButtonSize,
                iconTint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        else -> {
            EnclaveSecondaryIconButton(
                onClick = { ttsPlaybackActionButtonArgs.onPlayAudio(ttsPlaybackActionButtonArgs.contentText) },
                icon = Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = "Read aloud",
                size = ActionIconButtonSize,
                iconTint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@Composable
private fun SourcesChip(onShowSources: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .padding(start = 4.dp)
                .enclaveSurface(
                    backgroundColor =
                        EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.5f),
                    borderColor = enclaveBorderColor(),
                    shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.largeCorner),
                ).clickable { onShowSources() }
                .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Link,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "Sources",
            style =
                EnclaveThemeAccessor.spec.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                ),
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
private fun OverflowActionsMenu(
    messageId: String,
    onStatsClick: (String) -> Unit,
) {
    var overflowExpanded by remember { mutableStateOf(false) }
    Box {
        EnclaveSecondaryIconButton(
            onClick = { overflowExpanded = true },
            icon = Icons.Default.MoreVert,
            contentDescription = "More response actions",
            size = ActionIconButtonSize,
            iconTint = EnclaveThemeAccessor.colors.textMuted,
        )
        DropdownMenu(
            expanded = overflowExpanded,
            onDismissRequest = { overflowExpanded = false },
            modifier = Modifier.enclaveMenuSurface(),
        ) {
            AssistantResponseMenuContent(
                onStatsClick = {
                    overflowExpanded = false
                    onStatsClick(messageId)
                },
            )
        }
    }
}

/**
 * Overflow-menu item content for [AssistantResponseActionRow] (ENC-444):
 * the single definition of the items, shared by the production
 * `DropdownMenu` and the screenshot staging so the goldens pin
 * production content.
 */
@Composable
internal fun AssistantResponseMenuContent(
    onStatsClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                text = "Stats",
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.BarChart,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted,
            )
        },
        onClick = onStatsClick,
    )
}
