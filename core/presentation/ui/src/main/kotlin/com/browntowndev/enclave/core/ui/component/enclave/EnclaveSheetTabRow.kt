package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Sheet tabs on the M3 [PrimaryTabRow]/[Tab] primitives (ENC-1070) over
 * the spec's `surfaceRaised` role, matching [EnclaveModalBottomSheet]'s
 * spec-sourced container (ENC-443). Fixed layout (equal-width tabs, as
 * the former custom row) because the tab strip never scrolls at the
 * shipped tab counts. The selected 60%-width accent bar and the full-
 * width divider below the row keep the shipped geometry: the bar rides
 * the tab content (8.dp under the label, one spec border width tall)
 * and the divider renders after the row at the spec outlined border
 * width in `borderStrong`, so the TabRow's own indicator/divider slots
 * stay empty. Tab counts ride the label strings, unchanged. The
 * primitives add tab role + selected-state semantics the custom row
 * lacked. Each tab's height is pinned to the former row height
 * (12.dp pads + label line + 8.dp gap + bar) because the expressive
 * Tab minimum height would otherwise grow the strip.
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

    Column(modifier = modifier) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(background),
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedTabIndex,
                modifier = Modifier.fillMaxWidth(),
                containerColor = background,
                contentColor = spec.colors.textMuted,
                indicator = {},
                divider = {},
            ) {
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
}

@Composable
private fun ColumnScope.SheetTab(
    title: String,
    selected: Boolean,
    indicatorThickness: Dp,
    onClick: () -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec
    val labelLineHeight = with(LocalDensity.current) { spec.typography.titleSmall.lineHeight.toDp() }
    // The 3.dp offset absorbs the Tab primitive's internal vertical padding
    // in this M3 version (measured against the Sheet goldens: residual < 1.dp).
    val tabHeight = 12.dp + labelLineHeight + 8.dp + indicatorThickness + 12.dp - 3.dp
    Tab(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.requiredHeight(tabHeight),
        selectedContentColor = spec.colors.accent,
        unselectedContentColor = spec.colors.textMuted,
        text = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title,
                    style = spec.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
        },
    )
}
