package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Sheet tabs on the spec's `surfaceRaised` role so they match
 * [EnclaveModalBottomSheet]'s spec-sourced container (ENC-443). The tab
 * indicator and divider thickness read the spec's outlined border width
 * (Tonal 1.dp, Neo 2.dp — the former neo border width).
 */
@Composable
fun EnclaveSheetTabRow(
    selectedTabIndex: Int,
    tabs: List<String>,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = EnclaveThemeAccessor.spec
    val background = spec.colors.surfaceRaised
    val borderColor = enclaveBorderColor()
    val indicatorThickness = spec.surfacePolicy.outlinedBorderWidth

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(background),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { index, title ->
                SheetTab(
                    title = title,
                    selected = index == selectedTabIndex,
                    indicatorThickness = indicatorThickness,
                    onClick = { onTabSelected(index) },
                )
            }
        }
        HorizontalDivider(thickness = indicatorThickness, color = borderColor)
    }
}

@Composable
private fun RowScope.SheetTab(
    title: String,
    selected: Boolean,
    indicatorThickness: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec
    Column(
        modifier =
            Modifier
                .weight(1f)
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = spec.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color =
                if (selected) {
                    spec.colors.accent
                } else {
                    spec.colors.textMuted
                },
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (selected) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(0.6f)
                        .height(indicatorThickness)
                        .background(spec.colors.accent),
            )
        } else {
            Spacer(modifier = Modifier.height(indicatorThickness))
        }
    }
}
