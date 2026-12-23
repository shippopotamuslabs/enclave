package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ProviderTier1
import com.browntowndev.enclave.core.ui.theme.ProviderTier2
import com.browntowndev.enclave.core.ui.theme.ProviderTier3
import com.browntowndev.enclave.core.ui.theme.ProviderTierFast
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenRouterProvidersBottomSheet(
    openRouterEndpointsState: OpenRouterEndpointsUiState,
    selectedPreferredProvider: String?,
    onSelectPreferredProvider: (String?) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EnclaveModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
    ) {
        OpenRouterProvidersSheetContent(
            openRouterEndpointsState = openRouterEndpointsState,
            selectedPreferredProvider = selectedPreferredProvider,
            onSelectPreferredProvider = onSelectPreferredProvider,
            onDismissRequest = onDismissRequest,
        )
    }
}

enum class ProviderSortOption(
    val displayName: String,
) {
    PRICE("Price"),
    LATENCY("Latency"),
    THROUGHPUT("Throughput"),
    UPTIME("Uptime"),
}

@Composable
internal fun OpenRouterProvidersSheetContent(
    openRouterEndpointsState: OpenRouterEndpointsUiState,
    selectedPreferredProvider: String?,
    onSelectPreferredProvider: (String?) -> Unit,
    onDismissRequest: () -> Unit,
) {
    var currentSortOption by remember { mutableStateOf(ProviderSortOption.PRICE) }

    val sortedEndpoints =
        remember(openRouterEndpointsState.endpoints, currentSortOption) {
            sortedOpenRouterEndpoints(openRouterEndpointsState.endpoints, currentSortOption)
        }

    @Suppress("MagicNumber")
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f),
    ) {
        EnclaveSheetHeader(
            title = "Target Provider",
            subtitle = "Choose a preferred OpenRouter endpoint or use automatic routing.",
            onDismiss = onDismissRequest,
        )

        if (!openRouterEndpointsState.isLoading && !openRouterEndpointsState.hasError && openRouterEndpointsState.endpoints.isNotEmpty()) {
            ProviderSortHeaderRow(currentSortOption = currentSortOption, onSortSelected = { currentSortOption = it })
        }

        OpenRouterProvidersBody(
            openRouterEndpointsState = openRouterEndpointsState,
            sortedEndpoints = sortedEndpoints,
            selectedPreferredProvider = selectedPreferredProvider,
            onSelectPreferredProvider = onSelectPreferredProvider,
            onDismissRequest = onDismissRequest,
        )
    }
}

private fun sortedOpenRouterEndpoints(
    endpoints: List<OpenRouterModelEndpointUi>,
    sortOption: ProviderSortOption,
): List<OpenRouterModelEndpointUi> =
    when (sortOption) {
        ProviderSortOption.PRICE -> {
            endpoints.sortedWith(
                compareBy<OpenRouterModelEndpointUi> { it.promptPriceUsdPerMillion + it.completionPriceUsdPerMillion }
                    .thenBy { it.providerName },
            )
        }
        ProviderSortOption.LATENCY -> {
            endpoints.sortedWith(
                compareBy<OpenRouterModelEndpointUi> { it.latency30m ?: Double.MAX_VALUE }
                    .thenBy { it.providerName },
            )
        }
        ProviderSortOption.THROUGHPUT -> {
            endpoints.sortedWith(
                compareByDescending<OpenRouterModelEndpointUi> { it.throughput30m ?: -1.0 }
                    .thenBy { it.providerName },
            )
        }
        ProviderSortOption.UPTIME -> {
            endpoints.sortedWith(
                compareByDescending<OpenRouterModelEndpointUi> { it.uptime1d ?: -1.0 }
                    .thenBy { it.providerName },
            )
        }
    }

@Composable
private fun ProviderSortHeaderRow(
    currentSortOption: ProviderSortOption,
    onSortSelected: (ProviderSortOption) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = ShippopotamusSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        Text(
            text = "Sort by:",
            style = EnclaveThemeAccessor.spec.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            ProviderSortOption.entries.forEach { option ->
                ProviderSortChip(
                    option = option,
                    isSelected = currentSortOption == option,
                    onClick = { onSortSelected(option) },
                )
            }
        }
    }
}

@Composable
private fun ProviderSortChip(
    option: ProviderSortOption,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val chipBgColor =
        if (isSelected) {
            EnclaveThemeAccessor.colors.accent
        } else {
            EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.5f)
        }
    val chipTextColor =
        if (isSelected) {
            EnclaveThemeAccessor.colors.onAccent
        } else {
            EnclaveThemeAccessor.colors.textMuted
        }
    val cardBorderColor =
        if (isSelected) {
            EnclaveThemeAccessor.colors.accent
        } else {
            enclaveBorderColor()
        }
    Box(
        modifier =
            Modifier
                .background(
                    color = chipBgColor,
                    shape = EnclaveThemeAccessor.spec.shapes.thumbnailCorner,
                ).border(
                    width = 1.dp,
                    color = cardBorderColor,
                    shape = EnclaveThemeAccessor.spec.shapes.thumbnailCorner,
                ).clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = option.displayName,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = chipTextColor,
        )
    }
}

@Composable
private fun ColumnScope.OpenRouterProvidersBody(
    openRouterEndpointsState: OpenRouterEndpointsUiState,
    sortedEndpoints: List<OpenRouterModelEndpointUi>,
    selectedPreferredProvider: String?,
    onSelectPreferredProvider: (String?) -> Unit,
    onDismissRequest: () -> Unit,
) {
    when {
        openRouterEndpointsState.isLoading -> {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                EnclaveCircularProgressIndicator()
            }
        }

        openRouterEndpointsState.hasError -> {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Failed to load providers. OpenRouter will use automatic routing.",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.error,
                    textAlign = TextAlign.Center,
                )
            }
        }

        else -> {
            OpenRouterEndpointList(
                endpoints = openRouterEndpointsState.endpoints,
                sortedEndpoints = sortedEndpoints,
                selectedPreferredProvider = selectedPreferredProvider,
                onSelectPreferredProvider = onSelectPreferredProvider,
                onDismissRequest = onDismissRequest,
            )
        }
    }
}

@Composable
private fun ColumnScope.OpenRouterEndpointList(
    endpoints: List<OpenRouterModelEndpointUi>,
    sortedEndpoints: List<OpenRouterModelEndpointUi>,
    selectedPreferredProvider: String?,
    onSelectPreferredProvider: (String?) -> Unit,
    onDismissRequest: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.weight(1f, fill = false),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
    ) {
        item(key = "automatic-routing") {
            EnclaveSelectionCard(
                title = "Automatic routing",
                subtitle = "Let OpenRouter choose the best provider for each request.",
                isSelected = selectedPreferredProvider == null,
                onClick = {
                    onSelectPreferredProvider(null)
                    onDismissRequest()
                },
            )
        }

        items(
            items = sortedEndpoints,
            key = { it.providerSlug },
            contentType = { "openrouter_endpoint" },
        ) { endpoint ->
            OpenRouterEndpointCard(
                endpoint = endpoint,
                isSelected = selectedPreferredProvider == endpoint.providerSlug,
                onClick = {
                    onSelectPreferredProvider(endpoint.providerSlug)
                    onDismissRequest()
                },
            )
        }

        if (endpoints.isEmpty()) {
            item(key = "empty-endpoints") {
                Text(
                    text = "No providers returned for this model.",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.padding(vertical = ShippopotamusSpacing.s16),
                )
            }
        }
    }
}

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
