package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.util.formatFixed
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelPricingFormat

@Composable
fun OpenRouterEndpointCard(
    endpoint: OpenRouterModelEndpointUi,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = if (isSelected) EnclaveThemeAccessor.colors.accent else enclaveBorderColor()
    val backgroundColor =
        if (isSelected) {
            EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.35f)
        } else {
            EnclaveThemeAccessor.colors.surfaceRaised
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = backgroundColor,
                    borderColor = borderColor,
                    withShadow = false,
                ).clickable(onClick = onClick)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EndpointHeaderRow(endpoint = endpoint)
        EndpointChipsRow(endpoint = endpoint)
        EndpointPricingRow(endpoint = endpoint)
        EndpointMetricsColumn(endpoint = endpoint)
    }
}

@Composable
private fun EndpointHeaderRow(endpoint: OpenRouterModelEndpointUi) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                text = endpoint.providerName,
                style = EnclaveThemeAccessor.spec.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Text(
                text = endpoint.providerSlug,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        if (!endpoint.isOperational) {
            Text(
                text = "Offline",
                style = EnclaveThemeAccessor.spec.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.error,
                modifier =
                    Modifier
                        .background(
                            color = EnclaveThemeAccessor.colors.error.copy(alpha = 0.15f),
                            shape =
                                RoundedCornerShape(
                                    EnclaveThemeAccessor.spec.shapes.extraSmallCorner,
                                ),
                        ).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun EndpointChipsRow(endpoint: OpenRouterModelEndpointUi) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniChip(
            iconRes = com.browntowndev.enclave.core.ui.R.drawable.ic_context,
            text = "${endpoint.contextLength / 1_000}k context",
        )
        if (endpoint.quantization.isNotBlank() &&
            !endpoint.quantization.equals("unknown", ignoreCase = true) &&
            !endpoint.quantization.equals("none", ignoreCase = true)
        ) {
            MiniChip(
                iconRes = com.browntowndev.enclave.core.ui.R.drawable.ic_quantization,
                text = endpoint.quantization,
            )
        }
    }
}

@Composable
private fun EndpointPricingRow(endpoint: OpenRouterModelEndpointUi) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Input: ",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Text(
                text = ApiModelPricingFormat.displayUsdPerMillion(endpoint.promptPriceUsdPerMillion),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Output: ",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Text(
                text = ApiModelPricingFormat.displayUsdPerMillion(endpoint.completionPriceUsdPerMillion),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
    }
}

@Composable
private fun EndpointMetricsColumn(endpoint: OpenRouterModelEndpointUi) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        EndpointUptimeRow(endpoint = endpoint)
        EndpointLatencyRow(endpoint = endpoint)
        EndpointThroughputRow(endpoint = endpoint)
    }
}

@Composable
private fun EndpointUptimeRow(endpoint: OpenRouterModelEndpointUi) {
    val uptime1d = endpoint.uptime1d
    val uptimeBars =
        when {
            !endpoint.isOperational -> 0
            uptime1d == null -> 0
            uptime1d >= 99.9 -> 5
            uptime1d >= 99.0 -> 4
            uptime1d >= 95.0 -> 3
            uptime1d >= 90.0 -> 2
            else -> 1
        }
    val uptimeValue =
        if (uptime1d != null) {
            "${uptime1d.formatFixed(1)}%"
        } else {
            "N/A"
        }
    MetricRow(
        label = "Uptime (1d)",
        value = uptimeValue,
        activeBars = uptimeBars,
    )
}

@Composable
private fun EndpointLatencyRow(endpoint: OpenRouterModelEndpointUi) {
    val latency30m = endpoint.latency30m
    val latencyBars =
        when {
            !endpoint.isOperational -> 0
            latency30m == null -> 0
            latency30m <= 0.3 -> 5
            latency30m <= 0.6 -> 4
            latency30m <= 1.2 -> 3
            latency30m <= 2.5 -> 2
            else -> 1
        }
    val latencyValue =
        if (latency30m != null) {
            "${latency30m.formatFixed(2)}s"
        } else {
            "N/A"
        }
    MetricRow(
        label = "Latency (30m p50)",
        value = latencyValue,
        activeBars = latencyBars,
    )
}

@Composable
private fun EndpointThroughputRow(endpoint: OpenRouterModelEndpointUi) {
    val throughput30m = endpoint.throughput30m
    val throughputBars =
        when {
            !endpoint.isOperational -> 0
            throughput30m == null -> 0
            throughput30m >= 80.0 -> 5
            throughput30m >= 45.0 -> 4
            throughput30m >= 25.0 -> 3
            throughput30m >= 10.0 -> 2
            else -> 1
        }
    val throughputValue =
        if (throughput30m != null) {
            "${throughput30m.formatFixed(0)} tps"
        } else {
            "N/A"
        }
    MetricRow(
        label = "Throughput (30m)",
        value = throughputValue,
        activeBars = throughputBars,
    )
}
