package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

private val TAB_VERTICAL_PADDING = 12.dp
private val LABEL_BAR_GAP = 8.dp

/**
 * Sheet tabs on the M3 [PrimaryTabRow]/[Tab] primitives (ENC-1070) over
 * the spec's `surfaceRaised` role, matching [EnclaveModalBottomSheet]'s
 * spec-sourced container (ENC-443). Fixed layout (equal-width tabs, as
 * the former custom row) because the tab strip never scrolls at the
 * shipped tab counts.
 *
 * Geometry: the selected accent bar spans 60% of the tab width and
 * sits [LABEL_BAR_GAP] under the label, one spec border width tall;
 * the full-width divider renders after the row in `borderStrong`, so
 * the TabRow's own indicator/divider slots stay empty. Each tab uses
 * the generic [Tab] content overload, so no text-slot padding shrinks
 * the bar. The column background is the one paint owner; the TabRow
 * container stays transparent. Tab height is a floor
 * ([TAB_VERTICAL_PADDING] top and bottom, the label line, the gap,
 * and the bar — 53.dp at font scale 1.0), so a wrapped label or a
 * larger font grows the tab instead of clipping it. Tab counts ride
 * the label strings, unchanged. The primitives add tab role +
 * selected-state semantics the custom row lacked.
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
    val labelLineHeight = with(LocalDensity.current) { spec.typography.titleSmall.lineHeight.toDp() }
    val minTabHeight =
        TAB_VERTICAL_PADDING * 2 + labelLineHeight + LABEL_BAR_GAP + indicatorThickness

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(background),
    ) {
        PrimaryTabRow(
            selectedTabIndex = selectedTabIndex,
            modifier = Modifier.fillMaxWidth(),
            containerColor = Color.Transparent,
            contentColor = spec.colors.textMuted,
            indicator = {},
            divider = {},
        ) {
            tabs.forEachIndexed { index, title ->
                val selected = index == selectedTabIndex
                Tab(
                    selected = selected,
                    onClick = { onTabSelected(index) },
                    modifier = Modifier.heightIn(min = minTabHeight),
                    selectedContentColor = spec.colors.accent,
                    unselectedContentColor = spec.colors.textMuted,
                    content = {
                        SheetTab(
                            title = title,
                            selected = selected,
                            indicatorThickness = indicatorThickness,
                        )
                    },
                )
            }
        }
        HorizontalDivider(thickness = indicatorThickness, color = borderColor)
    }
}

@Composable
private fun SheetTab(
    title: String,
    selected: Boolean,
    indicatorThickness: Dp,
) {
    val spec = EnclaveThemeAccessor.spec
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = TAB_VERTICAL_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = spec.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
        Spacer(modifier = Modifier.height(LABEL_BAR_GAP))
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
