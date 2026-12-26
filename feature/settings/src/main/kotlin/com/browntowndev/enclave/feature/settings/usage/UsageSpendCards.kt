package com.browntowndev.enclave.feature.settings.usage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveGroupDivider
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusShapeScale
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.settings.ProvidedUsageMeterStateUi
import com.browntowndev.enclave.feature.settings.ProvidedUsageSectionUi
import com.browntowndev.enclave.feature.settings.UsageSpendProviderRowUi

@Composable
private fun CardChip(text: String, testTag: String) {
    val colors = EnclaveThemeAccessor.colors
    val chipMod = Modifier
        .background(colors.surfaceSunken, EnclaveThemeAccessor.shapes.pillShape)
        .padding(horizontal = ShippopotamusSpacing.s8, vertical = ShippopotamusSpacing.s4)
        .testTag(testTag)
    Text(text, style = EnclaveThemeAccessor.spec.typography.labelLarge, color = colors.textMuted, modifier = chipMod)
}

/**
 * Sheet card surface (ENC-1138): 16dp radius, 16dp internal padding, filled
 * with `surfaceBase` so the card reads against the sheet's `surfaceRaised`
 * background. `EnclaveTelemetryMetricPanel` fills with the same
 * `surfaceRaised` as the sheet, which rendered the ENC-512 cards flat.
 */
@Composable
private fun UsageSpendCard(
    testTag: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cardShape = RoundedCornerShape(ShippopotamusShapeScale.large)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(ShippopotamusSpacing.s16)
                .testTag(testTag),
        content = content,
    )
}

@Composable
internal fun IncludedUsageCard(meter: ProvidedUsageSectionUi.ProvidedUsageMeterUi) {
    val colors = EnclaveThemeAccessor.colors
    val type = EnclaveThemeAccessor.spec.typography
    val stateColor = when (meter.state) {
        ProvidedUsageMeterStateUi.NORMAL -> colors.accent
        ProvidedUsageMeterStateUi.NEAR_CAP -> colors.warning
        ProvidedUsageMeterStateUi.EXHAUSTED -> colors.error
    }
    val pad = Modifier.padding(vertical = ShippopotamusSpacing.s8)
    val panelMod = Modifier.padding(bottom = ShippopotamusSpacing.s16)
    UsageSpendCard(testTag = "usage_spend_provided", modifier = panelMod) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val titleMod = Modifier.weight(1f).testTag("usage_spend_provided_title")
            Text("Included usage", style = type.titleSmall, fontWeight = FontWeight.Bold,
                color = colors.textPrimary, modifier = titleMod)
            CardChip(meter.chipLabel, "usage_spend_provided_chip")
        }
        val headlineRowMod = Modifier.fillMaxWidth().padding(top = ShippopotamusSpacing.s8)
        Row(modifier = headlineRowMod, verticalAlignment = Alignment.CenterVertically) {
            val headlineMod = Modifier.weight(1f).testTag("usage_spend_provided_headline")
            val headlineStyle = type.titleLarge.copy(fontFeatureSettings = "tnum")
            Text(meter.headlineLabel, style = headlineStyle, fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary, modifier = headlineMod)
            val pctStyle = type.titleMedium.copy(fontFeatureSettings = "tnum")
            val pctMod = Modifier.testTag("usage_spend_provided_percent")
            Text(meter.percentLabel, style = pctStyle, fontWeight = FontWeight.SemiBold, color = stateColor,
                textAlign = TextAlign.End, modifier = pctMod)
        }
        val meterMod = Modifier.fillMaxWidth().then(pad).height(ShippopotamusSpacing.s12)
            .clip(EnclaveThemeAccessor.shapes.pillShape).testTag("usage_spend_provided_meter")
        Box(modifier = meterMod) {
            val totalMod = Modifier.matchParentSize()
            LinearProgressIndicator(progress = { meter.totalFraction }, modifier = totalMod,
                color = stateColor.copy(alpha = 0.35f), trackColor = colors.surfaceSunken, gapSize = 0.dp, drawStopIndicator = {})
            LinearProgressIndicator(progress = { meter.settledFraction }, modifier = totalMod, color = stateColor,
                trackColor = Color.Transparent, gapSize = 0.dp, drawStopIndicator = {})
        }
        meter.legendLabel?.let { label ->
            val legendMod = Modifier.padding(vertical = ShippopotamusSpacing.s4)
                .testTag("usage_spend_provided_legend")
            Text(label, style = type.bodySmall, color = colors.textMuted, modifier = legendMod)
        }
        meter.statusLabel?.let { label ->
            val statusMod = Modifier.padding(vertical = ShippopotamusSpacing.s4)
                .testTag("usage_spend_provided_status")
            Text(label, style = type.bodyMedium, fontWeight = FontWeight.Bold, color = stateColor, modifier = statusMod)
        }
        EnclaveGroupDivider()
        SplitRow(Icons.Outlined.ChatBubbleOutline, "Tokens", meter.tokensLabel, "provided_tokens")
        EnclaveGroupDivider()
        SplitRow(Icons.Outlined.Memory, "Compute", meter.computeLabel, "provided_compute")
        EnclaveGroupDivider()
        Row(modifier = Modifier.fillMaxWidth().then(pad), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
            val resetMod = Modifier.padding(start = ShippopotamusSpacing.s8).testTag("usage_spend_provided_period")
            Text(meter.resetLabel, style = type.bodySmall, color = colors.textMuted, modifier = resetMod)
        }
    }
}

@Composable
private fun SplitRow(icon: ImageVector, label: String, value: String, tagSuffix: String) {
    val colors = EnclaveThemeAccessor.colors
    val type = EnclaveThemeAccessor.spec.typography
    val rowMod = Modifier.fillMaxWidth().padding(vertical = ShippopotamusSpacing.s12)
    Row(modifier = rowMod, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(20.dp))
        val labelMod = Modifier.weight(1f).padding(start = ShippopotamusSpacing.s12)
        Text(label, style = type.bodyMedium, color = colors.textMuted, modifier = labelMod)
        val valueStyle = type.bodyMedium.copy(fontFeatureSettings = "tnum")
        Text(value, style = valueStyle, fontWeight = FontWeight.SemiBold, color = colors.textPrimary,
            textAlign = TextAlign.End, modifier = Modifier.testTag("telemetry_metric_$tagSuffix"))
    }
}

@Composable
internal fun YourKeysCard(rows: List<UsageSpendProviderRowUi>) {
    val colors = EnclaveThemeAccessor.colors
    val type = EnclaveThemeAccessor.spec.typography
    UsageSpendCard(testTag = "usage_spend_your_keys") {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Your keys", style = type.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary,
                modifier = Modifier.weight(1f))
            CardChip("Not metered", "usage_spend_your_keys_chip")
        }
        if (rows.isEmpty()) {
            val emptyMod = Modifier.padding(top = ShippopotamusSpacing.s8)
            Text("No usage on your own keys this period.", style = type.bodyMedium, color = colors.textMuted, modifier = emptyMod)
        } else {
            rows.forEachIndexed { index, row ->
                if (index > 0) EnclaveGroupDivider()
                val rowMod = Modifier.fillMaxWidth().padding(vertical = ShippopotamusSpacing.s12)
                Row(modifier = rowMod, verticalAlignment = Alignment.CenterVertically) {
                    Text(row.providerLabel, style = type.bodyMedium, fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary, modifier = Modifier.weight(1f))
                    val actStyle = type.bodyMedium.copy(fontFeatureSettings = "tnum")
                    Text(row.activityLabel, style = actStyle, color = colors.textMuted, textAlign = TextAlign.End)
                }
            }
            EnclaveGroupDivider()
            val footMod = Modifier.padding(top = ShippopotamusSpacing.s8)
            val footText = "Billed by the provider to your key. Never counts against your included usage."
            Text(footText, style = type.bodySmall, color = colors.textMuted, modifier = footMod)
        }
    }
}
