package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SignalWifiOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassBarColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassEffect
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.util.FeatureFlags

// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun DownloadControls(
    status: DownloadStatusUi,
    wifiOnly: Boolean,
    canContinue: Boolean = false,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onDownloadOnMobileData: () -> Unit = {},
    onContinue: () -> Unit = {},
) {
    val allowCancel = FeatureFlags.ALLOW_CANCEL_DOWNLOAD
    val spec = EnclaveThemeAccessor.spec

    // Glass bottom chrome (ENC-441, Glass Bars Gospel §8.7 bottom-bar
    // style): under an active glass host + Tonal the bar blurs the content
    // scrolling beneath it (spec bottomBar: 20.dp blur, surfaceRaised @75%,
    // noise 0.5); solid `surfaceRaised` otherwise (Neo carve-out, no host).
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveGlassEffect(spec.glass.bottomBar)
                .background(enclaveGlassBarColor(spec.colors.surfaceRaised))
                .navigationBarsPadding() // Ensure controls sit above system navigation bar in edge-to-edge mode
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DownloadWifiOnlyToggle(wifiOnly = wifiOnly, onWifiOnlyChange = onWifiOnlyChange)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DownloadActionsRow(
                status = status,
                canContinue = canContinue,
                allowCancel = allowCancel,
                callbacks =
                    DownloadControlCallbacks(
                        onPause = onPause,
                        onResume = onResume,
                        onCancel = onCancel,
                        onRetry = onRetry,
                        onDownloadOnMobileData = onDownloadOnMobileData,
                        onContinue = onContinue,
                    ),
            )
        }
    }
}

private class DownloadControlCallbacks(
    val onPause: () -> Unit,
    val onResume: () -> Unit,
    val onCancel: () -> Unit,
    val onRetry: () -> Unit,
    val onDownloadOnMobileData: () -> Unit,
    val onContinue: () -> Unit,
)

@Composable
private fun DownloadWifiOnlyToggle(
    wifiOnly: Boolean,
    onWifiOnlyChange: (Boolean) -> Unit,
) {
    // WiFi-only toggle (Always visible) - Full row is clickable with 48dp min touch target
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = wifiOnly,
                    onValueChange = onWifiOnlyChange,
                    role = Role.Switch,
                ).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Download on Wi-Fi only",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.width(8.dp))
        EnclaveSwitch(
            checked = wifiOnly,
            onCheckedChange = null, // Handled by parent toggleable
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.DownloadActionsRow(
    status: DownloadStatusUi,
    canContinue: Boolean,
    allowCancel: Boolean,
    callbacks: DownloadControlCallbacks,
) {
    when {
        canContinue -> {
            EnclavePrimaryButton(
                text = "Continue",
                onClick = callbacks.onContinue,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        downloadShowsPrimaryAction(status) -> {
            if (allowCancel) {
                DownloadCancelButton(
                    onCancel = callbacks.onCancel,
                    modifier = Modifier.weight(1f),
                )
            }
            DownloadPrimaryActionButton(
                status = status,
                onPause = callbacks.onPause,
                onResume = callbacks.onResume,
                onDownloadOnMobileData = callbacks.onDownloadOnMobileData,
                modifier = Modifier.weight(1f),
            )
        }
        status == DownloadStatusUi.ERROR -> {
            EnclavePrimaryButton(
                text = "Retry All",
                onClick = callbacks.onRetry,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Default.Refresh,
            )
        }
        else -> {
            if (status != DownloadStatusUi.READY && allowCancel) {
                DownloadCancelButton(
                    onCancel = callbacks.onCancel,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun downloadShowsPrimaryAction(status: DownloadStatusUi): Boolean =
    status == DownloadStatusUi.DOWNLOADING ||
        status == DownloadStatusUi.FINALIZING ||
        status == DownloadStatusUi.PAUSED ||
        status == DownloadStatusUi.WIFI_BLOCKED

private fun downloadPrimaryButtonText(status: DownloadStatusUi): String =
    when (status) {
        DownloadStatusUi.DOWNLOADING, DownloadStatusUi.FINALIZING -> "Pause"
        DownloadStatusUi.PAUSED -> "Resume"
        DownloadStatusUi.WIFI_BLOCKED -> "Use Mobile Data"
        else -> ""
    }

private fun downloadPrimaryButtonIcon(status: DownloadStatusUi): androidx.compose.ui.graphics.vector.ImageVector? =
    when (status) {
        DownloadStatusUi.DOWNLOADING, DownloadStatusUi.FINALIZING -> Icons.Default.Pause
        DownloadStatusUi.PAUSED -> Icons.Default.PlayArrow
        DownloadStatusUi.WIFI_BLOCKED -> Icons.Default.SignalWifiOff
        else -> null
    }

@Composable
private fun DownloadPrimaryActionButton(
    status: DownloadStatusUi,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDownloadOnMobileData: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclavePrimaryButton(
        text = downloadPrimaryButtonText(status),
        onClick = downloadPrimaryButtonAction(status, onPause, onResume, onDownloadOnMobileData),
        modifier = modifier,
        icon = downloadPrimaryButtonIcon(status),
    )
}

private fun downloadPrimaryButtonAction(
    status: DownloadStatusUi,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDownloadOnMobileData: () -> Unit,
): () -> Unit =
    when (status) {
        DownloadStatusUi.DOWNLOADING, DownloadStatusUi.FINALIZING -> onPause
        DownloadStatusUi.PAUSED -> onResume
        DownloadStatusUi.WIFI_BLOCKED -> onDownloadOnMobileData
        else -> onPause
    }

@Composable
private fun DownloadCancelButton(
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveSecondaryButton(
        text = "Cancel",
        onClick = onCancel,
        modifier = modifier,
    )
}
