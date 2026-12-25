package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    val actionLabel =
        when (notice?.action) {
            ChatNoticeAction.RETRY -> "Retry"
            ChatNoticeAction.UPGRADE -> "Upgrade"
            null -> null
        }
    Snackbar(
        modifier = modifier,
        containerColor = EnclaveThemeAccessor.colors.textPrimary,
        contentColor = EnclaveThemeAccessor.colors.surfaceBase,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = data.visuals.message,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            // Content-lambda buttons inherit the Snackbar content color
            // (surfaceBase on textPrimary); the text overload would pin
            // the theme primary color and fail contrast here (ENC-1073).
            EnclaveTextButton(onClick = { data.dismiss() }) {
                Text(
                    text = "Ok",
                    style = EnclaveThemeAccessor.spec.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (actionLabel != null && notice != null) {
                EnclaveTextButton(
                    onClick = {
                        when (notice.action) {
                            ChatNoticeAction.RETRY -> onNoticeRetry(notice.id)
                            ChatNoticeAction.UPGRADE -> onNoticeUpgrade(notice.id)
                            null -> Unit
                        }
                        data.dismiss()
                    },
                ) {
                    Text(
                        text = actionLabel,
                        style = EnclaveThemeAccessor.spec.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
