package com.browntowndev.enclave.feature.chat.components.messagebubble

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveShadowColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.FileAttachmentUi
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.core.ui.util.rememberCopyToClipboard

private const val USER_BUBBLE_WIDTH_FRACTION = 0.85f

@Composable
internal fun UserBubble(
    modifier: Modifier = Modifier,
    message: ChatMessage,
    onEditClick: (String) -> Unit = {},
) {
    val copyToClipboard = rememberCopyToClipboard("Enclave Response")
    var showActions by remember { mutableStateOf(false) }
    var fullscreenImageUri by remember { mutableStateOf<String?>(null) }

    fullscreenImageUri?.let { imageUri ->
        FullscreenImageDialog(
            imageUri = imageUri,
            onDismiss = { fullscreenImageUri = null },
        )
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        Column(
            horizontalAlignment = Alignment.End,
        ) {
            UserBubbleImagePreviews(
                imageUris = message.content.imageUris,
                onImageClick = { fullscreenImageUri = it },
            )

            UserBubbleBox(
                message = message,
                showActions = showActions,
                onToggleActions = { showActions = !showActions },
                onCopyCode = copyToClipboard,
            )

            Text(
                text = message.formattedTimestamp,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                textAlign = TextAlign.End,
                modifier =
                    Modifier
                        .fillMaxWidth(fraction = USER_BUBBLE_WIDTH_FRACTION)
                        .padding(top = 4.dp, end = 2.dp),
            )

            BubbleActions(
                visible = showActions,
                onEditClick = {
                    onEditClick(message.content.text)
                    showActions = false
                },
                onCopyClick = {
                    copyToClipboard(message.content.text)
                    showActions = false
                },
            )
        }
    }
}

/**
 * Text-only bubble (ENC-1210 F5): the same production bubble chrome for a
 * bare user text with no attachments or timestamp, e.g. a consumed steer
 * rendered in place inside an assistant transcript. Delegates to the
 * message overload so pixels match a real user bubble exactly.
 */
@Composable
internal fun UserBubble(
    modifier: Modifier = Modifier,
    text: String,
) {
    UserBubble(
        modifier = modifier,
        message =
            ChatMessage(
                id = "",
                chatId = "",
                role = MessageRole.User,
                content = ContentUi(text = text),
                formattedTimestamp = "",
            ),
    )
}

@Composable
private fun UserBubbleBox(
    message: ChatMessage,
    showActions: Boolean,
    onToggleActions: () -> Unit,
    onCopyCode: (String) -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth(fraction = USER_BUBBLE_WIDTH_FRACTION)
                .padding(
                    end = 2.dp,
                    bottom = EnclaveThemeAccessor.elevations.userBubbleShadowOffset,
                ).zIndex(1f)
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = true,
                    shadowColor = enclaveShadowColor(),
                    shadowOffset = EnclaveThemeAccessor.elevations.userBubbleShadowOffset,
                    shape = EnclaveThemeAccessor.shapes.userBubbleShape,
                ).clickable(
                    onClickLabel = if (showActions) "Hide message actions" else "Show message actions",
                    onClick = onToggleActions,
                ),
    ) {
        Column(modifier = Modifier.padding(EnclaveThemeAccessor.screenHorizontalPadding)) {
            val bubbleContentColor = EnclaveThemeAccessor.colors.textPrimary
            UserBubbleFileAttachments(attachments = message.content.fileAttachments)
            SelectionContainer(modifier = Modifier.fillMaxWidth()) {
                CompositionLocalProvider(LocalContentColor provides bubbleContentColor) {
                    UserBubbleMessageBody(
                        contentText = message.content.text,
                        contentColor = bubbleContentColor,
                        hasImages = message.content.imageUris.isNotEmpty(),
                        onCopyCode = onCopyCode,
                    )
                }
            }
        }
    }
}

@Composable
private fun UserBubbleImagePreviews(
    imageUris: List<String>,
    onImageClick: (String) -> Unit,
) {
    if (imageUris.isEmpty()) return

    Row(
        modifier =
            Modifier
                .padding(bottom = 4.dp)
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        imageUris.forEach { imageUri ->
            AsyncImage(
                model = imageUri,
                contentDescription = "Attached image",
                modifier =
                    Modifier
                        .widthIn(max = 120.dp)
                        .heightIn(max = 120.dp)
                        .clip(EnclaveThemeAccessor.shapes.panel)
                        .clickable { onImageClick(imageUri) },
            )
        }
    }
}

@Composable
private fun UserBubbleFileAttachments(attachments: List<FileAttachmentUi>) {
    if (attachments.isEmpty()) return

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        attachments.forEach { attachment ->
            EnclaveFilterChip(
                label = attachment.name,
                selected = false,
                onClick = { /* Open viewer potentially */ },
            )
        }
    }
}

@Composable
private fun UserBubbleMessageBody(
    contentText: String,
    contentColor: Color,
    hasImages: Boolean,
    onCopyCode: (String) -> Unit,
) {
    if (contentText.isBlank()) {
        if (!hasImages) {
            Text(
                text = "",
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = contentColor,
            )
        }
        return
    }

    if (contentText.contains("```")) {
        val codeContent =
            contentText
                .substringAfter("```")
                .substringBeforeLast("```")
                .trim()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
        ) {
            Text(
                text = codeContent,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = contentColor,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(end = 8.dp),
            )
            EnclaveSecondaryIconButton(
                onClick = { onCopyCode(codeContent) },
                icon = painterResource(R.drawable.content_copy),
                contentDescription = "Copy code",
                iconTint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    } else {
        ExpandableTruncatableMessageText(
            text = contentText,
            color = contentColor,
        )
    }
}

@Composable
private fun FullscreenImageDialog(
    imageUri: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(EnclaveThemeAccessor.colors.mediaStage.copy(alpha = 0.8f))
                    .systemBarsPadding(),
        ) {
            AsyncImage(
                model = imageUri,
                contentDescription = "Fullscreen preview",
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                contentScale = ContentScale.Fit,
            )
            EnclaveSecondaryIconButton(
                onClick = onDismiss,
                icon = Icons.Default.Close,
                contentDescription = "Close preview",
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp),
                iconTint = EnclaveThemeAccessor.colors.onMedia,
            )
        }
    }
}
