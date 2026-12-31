package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ProviderTier1
import com.browntowndev.enclave.core.ui.theme.ProviderTier2
import com.browntowndev.enclave.core.ui.theme.ProviderTier3
import com.browntowndev.enclave.core.ui.theme.ProviderTierFast
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
fun MetricSignalStrengthIndicator(
    activeBars: Int,
    modifier: Modifier = Modifier,
    totalBars: Int = 5,
    inactiveColor: Color = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.2f),
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        @Suppress("MagicNumber")
        for (i in 1..totalBars) {
            val barHeight = (4 + i * 3).dp // 7.dp, 10.dp, 13.dp, 16.dp, 19.dp
            val isFilled = i <= activeBars

            // Color-code active bars: 1=Red, 2=Orange, 3=Yellow, 4/5=Green
            val barColor =
                if (isFilled) {
                    when (activeBars) {
                        1 -> ProviderTier1
                        2 -> ProviderTier2
                        3 -> ProviderTier3
                        else -> ProviderTierFast
                    }
                } else {
                    inactiveColor
                }

            Box(
                modifier =
                    Modifier
                        .width(4.dp)
                        .height(barHeight)
                        .background(color = barColor)
                        .border(width = 1.dp, color = enclaveBorderColor()),
            )
        }
    }
}

@Composable
fun MiniChip(
    iconRes: Int,
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .background(
                    color = EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.5f),
                    shape = EnclaveThemeAccessor.spec.shapes.thumbnailCorner,
                ).padding(horizontal = ShippopotamusSpacing.s8, vertical = ShippopotamusSpacing.s4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = EnclaveThemeAccessor.colors.textMuted,
        )
        Text(
            text = text,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
fun MetricRow(
    label: String,
    value: String,
    activeBars: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        ) {
            MetricSignalStrengthIndicator(
                activeBars = activeBars,
                modifier = Modifier.width(32.dp),
            )
            Text(
                text = value,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textPrimary,
                textAlign = TextAlign.End,
                modifier = Modifier.width(56.dp),
            )
        }
    }
}
