package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * ENC-1073 snackbar host content: native Material [Snackbar] with custom
 * content carrying both actions (Ok plus Retry or Upgrade), since the
 * native snackbar has a single action slot. Styling comes from the
 * Material theme (Gospel tokens), not hand-rolled colors.
 */
/** Host-slot lambda for [EnclaveTabScaffold]'s snackbarHost (ENC-1073). */
internal fun chatNoticeSnackbarHostSlot(args: ChatScreenArgs): @Composable (SnackbarHostState) -> Unit = { hostState ->
    ChatNoticeSnackbarHost(
        args = args,
        hostState = hostState,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
internal fun ChatNoticeSnackbarHost(
    args: ChatScreenArgs,
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val notice = args.showingNotice
    val onNoticeRetry = args.onNoticeRetry
    val onNoticeUpgrade = args.onNoticeUpgrade
    val onNoticeDismiss = args.onNoticeDismiss
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        ChatNoticeSnackbar(
            data = data,
            notice = notice,
            onNoticeRetry = onNoticeRetry,
            onNoticeUpgrade = onNoticeUpgrade,
        )
    }
    // Deterministic first-frame render: the host's enter animation has not
    // run yet on the frame previews/screenshots capture, and live users get
    // the notice instantly either way. Shows only until the host takes over.
    val pending = notice
    if (pending != null && hostState.currentSnackbarData == null) {
        ChatNoticeSnackbar(
            data = pendingNoticeData(pending) { onNoticeDismiss(pending.id) },
            notice = pending,
            onNoticeRetry = onNoticeRetry,
            onNoticeUpgrade = onNoticeUpgrade,
        )
    }
}

/** State-backed [SnackbarData] for the deterministic first-frame render. */
private fun pendingNoticeData(
    notice: ChatNotice,
    onDismiss: () -> Unit,
): SnackbarData =
    object : SnackbarData {
        override val visuals: SnackbarVisuals =
            object : SnackbarVisuals {
                override val message: String = notice.message
                override val actionLabel: String? = null
                override val withDismissAction: Boolean = false
                override val duration: SnackbarDuration = SnackbarDuration.Long
            }

        override fun dismiss() = onDismiss()

        override fun performAction() = Unit
    }

@Composable
private fun ChatNoticeSnackbar(
    data: SnackbarData,
    notice: ChatNotice?,
    onNoticeRetry: (Long) -> Unit,
    onNoticeUpgrade: (Long) -> Unit,
) {
    val actionLabel =
        when (notice?.action) {
            ChatNoticeAction.RETRY -> "Retry"
            ChatNoticeAction.UPGRADE -> "Upgrade"
            null -> null
        }
    Snackbar(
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
            EnclaveTextButton(
                text = "Ok",
                onClick = { data.dismiss() },
            )
            if (actionLabel != null && notice != null) {
                EnclaveTextButton(
                    text = actionLabel,
                    onClick = {
                        when (notice.action) {
                            ChatNoticeAction.RETRY -> onNoticeRetry(notice.id)
                            ChatNoticeAction.UPGRADE -> onNoticeUpgrade(notice.id)
                            null -> Unit
                        }
                        data.dismiss()
                    },
                )
            }
        }
    }
}
