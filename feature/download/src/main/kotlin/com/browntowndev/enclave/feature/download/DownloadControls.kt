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

        // Action buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                canContinue -> {
                    EnclavePrimaryButton(
                        text = "Continue",
                        onClick = onContinue,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                status == DownloadStatusUi.DOWNLOADING ||
                    status == DownloadStatusUi.FINALIZING
                -> {
                    if (allowCancel) {
                        EnclaveSecondaryButton(
                            text = "Cancel",
                            onClick = onCancel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    EnclavePrimaryButton(
                        text = "Pause",
                        onClick = onPause,
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.Pause,
                    )
                }
                status == DownloadStatusUi.PAUSED -> {
                    if (allowCancel) {
                        EnclaveSecondaryButton(
                            text = "Cancel",
                            onClick = onCancel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    EnclavePrimaryButton(
                        text = "Resume",
                        onClick = onResume,
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.PlayArrow,
                    )
                }
                status == DownloadStatusUi.WIFI_BLOCKED -> {
                    if (allowCancel) {
                        EnclaveSecondaryButton(
                            text = "Cancel",
                            onClick = onCancel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    EnclavePrimaryButton(
                        text = "Use Mobile Data",
                        onClick = onDownloadOnMobileData,
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.SignalWifiOff,
                    )
                }
                status == DownloadStatusUi.ERROR -> {
                    EnclavePrimaryButton(
                        text = "Retry All",
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Default.Refresh,
                    )
                }
                else -> {
                    if (status != DownloadStatusUi.READY &&
                        status != DownloadStatusUi.FINALIZING &&
                        allowCancel
                    ) {
                        EnclaveSecondaryButton(
                            text = "Cancel",
                            onClick = onCancel,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
