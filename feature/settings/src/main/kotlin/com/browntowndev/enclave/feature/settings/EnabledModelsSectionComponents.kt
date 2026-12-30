package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.DataCollectionChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch
import com.browntowndev.enclave.core.ui.component.enclave.ProvidersDownChip
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal const val ENABLED_MODELS_MEDIA_PARTNER_LINE = "Runs on Fal.ai · image, video and speech models"
internal const val ENABLED_MODELS_TRENDING_CLOUD_CAPTION = "Cached · Weekly OpenRouter"
internal const val ENABLED_MODELS_TRENDING_MEDIA_CAPTION = "Cached · Fal Explore order"
internal const val ENABLED_MODELS_PINNED_CAPTION = "Pinned from your list"

private const val CATEGORY_CHIP_BG_ALPHA = 0.14f
private const val TRENDING_ICON_INLINE_ID = "trending"
private val REFRESH_TARGET_SIZE = 48.dp

@Composable
internal fun EnabledModelsCatalogHeaderBlock(
    headerLabel: String?,
    partnerLine: String?,
    blockedMessage: String?,
    onRefreshClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (listOf(headerLabel, partnerLine, blockedMessage, onRefreshClick).all { it == null }) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
    ) {
        if (headerLabel != null || onRefreshClick != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = headerLabel.orEmpty(),
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                onRefreshClick?.let { onRefresh ->
                    EnclaveIconButton(
                        onClick = onRefresh,
                        icon = Icons.Default.Refresh,
                        contentDescription = "Refresh models",
                        size = REFRESH_TARGET_SIZE,
                    )
                }
            }
        }
        partnerLine?.let { line ->
            Text(
                text = line,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        blockedMessage?.let { message ->
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
    }
}

@Composable
internal fun EnabledModelsCountSectionHeader(
    title: String,
    count: Int? = null,
    caption: String? = null,
    modifier: Modifier = Modifier,
) {
    val primaryColor = EnclaveThemeAccessor.colors.textPrimary
    val mutedColor = EnclaveThemeAccessor.colors.textMuted
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text =
                buildAnnotatedString {
                    withStyle(SpanStyle(color = primaryColor, fontWeight = FontWeight.SemiBold)) {
                        append(title)
                    }
                    if (count != null) {
                        withStyle(SpanStyle(color = mutedColor, fontWeight = FontWeight.Normal)) {
                            append(" · $count")
                        }
                    }
                },
            style = EnclaveThemeAccessor.spec.typography.titleSmall,
        )
        caption?.let { text ->
            Text(
                text = text,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = mutedColor,
            )
        }
    }
}

@Composable
internal fun EnabledModelsSortChip(
    sortOption: EnabledModelsSortOptionUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isAscending = sortOption.direction == EnabledModelsSortDirectionUi.ASCENDING
    val sortArrow = if (isAscending) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward
    EnclaveFilterChip(
        label = "Sort: ${sortOption.fieldLabel}",
        selected = false,
        onClick = onClick,
        modifier = modifier,
        trailingIcon = {
            Icon(
                imageVector = sortArrow,
                contentDescription = if (isAscending) "Ascending" else "Descending",
                modifier = Modifier.size(16.dp),
            )
        },
    )
}

@Composable
internal fun EnabledModelRow(
    model: EnabledModelUi,
    onCheckedChange: (Boolean) -> Unit,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).padding(
                    start = ShippopotamusSpacing.s16,
                    end = if (onClick != null) ShippopotamusSpacing.s12 else ShippopotamusSpacing.s16,
                    top = ShippopotamusSpacing.s12,
                    bottom = ShippopotamusSpacing.s12,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        model.trendingRank?.let { rank ->
            Text(
                text = "$rank",
                style = EnclaveThemeAccessor.spec.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = EnclaveThemeAccessor.colors.accent,
                modifier = Modifier.width(24.dp),
            )
        }
        EnabledModelRowBody(
            model = model,
            onClick = onClick,
            modifier = Modifier.weight(1f),
        )
        EnabledModelRowTrailing(
            isEnabled = model.isEnabled,
            onCheckedChange = onCheckedChange,
            showChevron = onClick != null,
        )
    }
}

@Composable
private fun EnabledModelRowBody(
    model: EnabledModelUi,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
    ) {
        val isTrending = model.trendingRank != null
        val titleStyle = EnclaveThemeAccessor.spec.typography.titleMedium
        val titleText =
            buildAnnotatedString {
                append(model.displayName)
                if (isTrending) {
                    append("\u00A0")
                    appendInlineContent(id = TRENDING_ICON_INLINE_ID, alternateText = "Trending")
                }
            }
        Text(
            text = titleText,
            inlineContent = trendingInlineContent(isTrending, titleStyle.fontSize),
            style = titleStyle,
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val detailLines =
            listOfNotNull(
                model.lab.takeIf { it.isNotEmpty() },
                model.priceLabel.takeIf { it.isNotEmpty() },
                model.contextLabel.takeIf { it.isNotEmpty() },
                // Multi-task media rows carry the beyond-chip tasks here;
                // they differ from the chip label, so they stay visible.
                model.capabilityLabel.takeIf {
                    it.isNotEmpty() && (model.categoryLabel.isEmpty() || it != model.categoryLabel)
                },
                model.assignedSlotLabels.takeIf { it.isNotEmpty() }?.let { slots ->
                    "Assigned to ${slots.joinToString()}"
                },
            )
        ModelDetailLines(detailLines)
        if (model.categoryLabel.isNotEmpty()) {
            MediaCategoryChip(label = model.categoryLabel)
        }
        if (model.allProvidersDown) {
            ProvidersDownChip()
        }
        if (model.requiresDataCollection) {
            DataCollectionChip()
        }
    }
}

@Composable
private fun EnabledModelRowTrailing(
    isEnabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showChevron: Boolean,
) {
    EnclaveSwitch(checked = isEnabled, onCheckedChange = onCheckedChange)
    if (showChevron) {
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s4))
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun trendingInlineContent(
    isTrending: Boolean,
    iconSize: androidx.compose.ui.unit.TextUnit,
): Map<String, InlineTextContent> =
    if (!isTrending) {
        emptyMap()
    } else {
        mapOf(
            TRENDING_ICON_INLINE_ID to
                InlineTextContent(
                    Placeholder(
                        width = iconSize,
                        height = iconSize,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                        contentDescription = "Trending",
                        tint = EnclaveThemeAccessor.colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                },
        )
    }

@Composable
private fun MediaCategoryChip(label: String) {
    Text(
        text = label,
        style = EnclaveThemeAccessor.spec.typography.labelSmall,
        color = EnclaveThemeAccessor.colors.textPrimary,
        modifier =
            Modifier
                .padding(top = ShippopotamusSpacing.s4)
                .clip(EnclaveThemeAccessor.shapes.pillShape)
                .background(EnclaveThemeAccessor.colors.accent.copy(alpha = CATEGORY_CHIP_BG_ALPHA))
                .padding(horizontal = ShippopotamusSpacing.s8, vertical = ShippopotamusSpacing.s4),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaExplicitSearchControls(
    search: MediaSearchUiState,
    sortOption: EnabledModelsSortOptionUi,
    handlers: MediaSearchHandlers,
    onSortClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // While a search runs, the filters lock like the Search button: the
    // coordinator snapshots them at submit, so mid-flight edits go stale.
    val filtersLocked = search.status == MediaSearchStatusUi.LOADING
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        EnclaveSearchField(
            value = search.query,
            onValueChange = { changed -> if (!filtersLocked) handlers.onQueryChange(changed) },
            placeholder = "Search Fal models",
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        ) {
            MEDIA_CATEGORY_FILTERS.forEach { (value, label) ->
                EnclaveFilterChip(
                    label = label,
                    selected = search.category == value,
                    onClick = { if (!filtersLocked) handlers.onCategoryChange(value) },
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        ) {
            MEDIA_STATUS_FILTERS.forEach { (value, label) ->
                EnclaveFilterChip(
                    label = label,
                    selected = search.statusFilter == value,
                    onClick = { if (!filtersLocked) handlers.onStatusFilterChange(value) },
                )
            }
            EnabledModelsSortChip(sortOption = sortOption, onClick = onSortClick)
        }
        EnclavePrimaryButton(
            text = "Search",
            onClick = handlers.onSubmit,
            enabled = search.status != MediaSearchStatusUi.LOADING,
            modifier = Modifier.fillMaxWidth(),
        )
        MediaSearchStatusFeedback(search = search)
    }
}

@Composable
private fun MediaSearchStatusFeedback(search: MediaSearchUiState) {
    when (search.status) {
        MediaSearchStatusUi.IDLE -> Unit
        MediaSearchStatusUi.LOADING ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            ) {
                EnclaveCircularProgressIndicator()
                Text(
                    text = "Searching Fal models…",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        MediaSearchStatusUi.BACKOFF,
        MediaSearchStatusUi.FAILED,
        ->
            search.message?.let { message ->
                Text(
                    text = message,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        MediaSearchStatusUi.LOADED ->
            if (search.results.isEmpty()) {
                Text(
                    text = "No Fal models match your search.",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
    }
}
