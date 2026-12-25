package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * ENC-1073 snackbar host content: native Material [Snackbar] with custom
 * content carrying both actions (Ok plus Retry or Upgrade), since the
 * native snackbar has a single action slot. Styling comes from the
 * Material theme (Gospel tokens), not hand-rolled colors.
 */
/** ENC-1073 notice actions beside Ok, grouped for the snackbar holder. */
internal class ChatNoticeCallbacks(
    val onRetry: (Long) -> Unit,
    val onUpgrade: (Long) -> Unit,
    val onDismiss: (Long) -> Unit,
)

/**
 * ENC-1073 snackbar state for [ChatScreen]: the host state, the notice
 * currently showing, and its callbacks in one holder.
 *
 * [previewSnackbarData] is a preview/screenshot-only seam: when set, the
 * host slot renders [ChatNoticeSnackbar] directly with that fake data
 * instead of the production [SnackbarHost], so a frozen first frame shows
 * the notice. Production (ChatRoute) never sets it.
 */
internal class ChatNoticeSnackbarHolder(
    val hostState: SnackbarHostState,
    val showingNotice: ChatNotice?,
    val callbacks: ChatNoticeCallbacks,
    val previewSnackbarData: SnackbarData? = null,
)

/** Host-slot lambda for [EnclaveTabScaffold]'s snackbarHost (ENC-1073). */
internal fun chatNoticeSnackbarHostSlot(
    holder: ChatNoticeSnackbarHolder,
): @Composable (SnackbarHostState) -> Unit = { hostState ->
    val notice = holder.showingNotice
    val previewData = holder.previewSnackbarData
    if (notice != null && previewData != null) {
        // Same inset as the production SnackbarHost below, so preview and
        // screenshot frames match what users see.
        ChatNoticeSnackbar(
            data = previewData,
            notice = notice,
            onNoticeRetry = holder.callbacks.onRetry,
            onNoticeUpgrade = holder.callbacks.onUpgrade,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        )
    } else {
        SnackbarHost(
            hostState = hostState,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        ) { data ->
            ChatNoticeSnackbar(
                data = data,
                notice = notice,
                onNoticeRetry = holder.callbacks.onRetry,
                onNoticeUpgrade = holder.callbacks.onUpgrade,
            )
        }
    }
}

@Composable
internal fun ChatNoticeSnackbar(
    data: SnackbarData,
    notice: ChatNotice?,
    onNoticeRetry: (Long) -> Unit,
    onNoticeUpgrade: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EnclaveThemeAccessor.colors
    Snackbar(
        modifier = modifier,
        containerColor = colors.textPrimary,
        contentColor = colors.surfaceBase,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            ChatNoticeHeader(
                message = data.visuals.message,
                subtitle = notice?.subtitle,
                onDismiss = { data.dismiss() },
            )
            Spacer(modifier = Modifier.height(12.dp))
            ChatNoticeActionRow(
                notice = notice,
                onNoticeRetry = onNoticeRetry,
                onNoticeUpgrade = onNoticeUpgrade,
                onDismiss = { data.dismiss() },
            )
        }
    }
}

/** Top row: error icon, title/subtitle column, X dismiss (like Ok). */
@Composable
private fun ChatNoticeHeader(
    message: String,
    subtitle: String?,
    onDismiss: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    val contentColor = colors.surfaceBase
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Filled.Error,
            contentDescription = null,
            tint = colors.error,
            modifier = Modifier.padding(top = 2.dp).size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
            )
            val mutedSubtitle = subtitle?.takeIf { it.isNotBlank() }
            if (mutedSubtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = mutedSubtitle,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.7f),
                )
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
        EnclaveIconButton(
            onClick = onDismiss,
            icon = Icons.Filled.Close,
            contentDescription = "Dismiss",
            size = 36.dp,
            iconTint = contentColor,
            withShadow = false,
        )
    }
}

/** Bottom row, end-aligned: muted Ok pill plus the filled action pill. */
@Composable
private fun ChatNoticeActionRow(
    notice: ChatNotice?,
    onNoticeRetry: (Long) -> Unit,
    onNoticeUpgrade: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    val contentColor = colors.surfaceBase
    val actionLabel =
        when (notice?.action) {
            ChatNoticeAction.RETRY -> "Retry"
            ChatNoticeAction.UPGRADE -> "Upgrade"
            null -> null
        }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Content-lambda buttons inherit the Snackbar content color
        // (surfaceBase on textPrimary); the text overload would pin
        // the theme primary color and fail contrast here (ENC-1073).
        // EnclavePrimaryButton/EnclaveSecondaryButton force a 52dp
        // minimum height and fillMaxWidth, so both pills use the
        // text-button route with a visible ~36dp pill background
        // inside the button's 48dp touch target.
        ChatNoticePillButton(
            text = "Ok",
            backgroundColor = contentColor.copy(alpha = 0.2f),
            contentColor = contentColor,
            onClick = onDismiss,
        )
        if (actionLabel != null && notice != null) {
            Spacer(modifier = Modifier.width(8.dp))
            ChatNoticePillButton(
                text = actionLabel,
                backgroundColor = colors.surfaceBase,
                contentColor = colors.textPrimary,
                onClick = {
                    when (notice.action) {
                        ChatNoticeAction.RETRY -> onNoticeRetry(notice.id)
                        ChatNoticeAction.UPGRADE -> onNoticeUpgrade(notice.id)
                        null -> Unit
                    }
                    onDismiss()
                },
            )
        }
    }
}

/** One snackbar pill action: visible pill surface, SemiBold labelLarge text. */
@Composable
private fun ChatNoticePillButton(
    text: String,
    backgroundColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    EnclaveTextButton(onClick = onClick) {
        Box(
            modifier =
                Modifier.clip(EnclaveThemeAccessor.shapes.pillShape)
                    .background(backgroundColor)
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = EnclaveThemeAccessor.spec.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
            )
        }
    }
}
