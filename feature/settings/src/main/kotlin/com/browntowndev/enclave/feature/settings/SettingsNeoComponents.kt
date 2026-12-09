package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.shimmerEffect
import com.browntowndev.enclave.core.ui.theme.EnclaveTextStyleSpec
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveTypography

@Composable
internal fun SettingsProviderCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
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
                ).clickable(onClick = onClick)
                .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = subtitle,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@Composable
internal fun SettingsAssignmentRow(
    displayLabel: String,
    presetName: String,
    providerName: String?,
    modelName: String?,
    isMultimodal: Boolean,
    modelTypeDescription: String,
    onEditClick: () -> Unit,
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
                ).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = displayLabel,
                    style = EnclaveThemeAccessor.spec.typography.labelLarge,
                    color = EnclaveThemeAccessor.colors.accent,
                    fontWeight = FontWeight.Bold,
                )
                if (isMultimodal) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = "Vision capable",
                        modifier = Modifier.size(16.dp),
                        tint = EnclaveThemeAccessor.colors.accent,
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                PersistentTooltip(description = modelTypeDescription)
            }
            Spacer(modifier = Modifier.size(4.dp))
            Text(
                text = presetName,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            providerName?.let {
                Text(
                    text = "Provider: $it",
                    style = EnclaveThemeAccessor.spec.typography.labelSmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            modelName?.let {
                Text(
                    text = "Model: $it",
                    style = EnclaveThemeAccessor.spec.typography.labelSmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
        EnclaveIconButton(
            onClick = onEditClick,
            icon = Icons.Default.Edit,
            contentDescription = "Change assignment",
        )
    }
}

@Composable
internal fun SettingsAssignmentRowSkeleton(
    progressState: State<Float>,
    baseColor: Color,
    highlightColor: Color,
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
                ).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier =
                    Modifier
                        .width(80.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(
                            progressState = progressState,
                            baseColor = baseColor,
                            highlightColor = highlightColor,
                        ),
            )
            Spacer(modifier = Modifier.size(6.dp))
            Box(
                modifier =
                    Modifier
                        .width(150.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(
                            progressState = progressState,
                            baseColor = baseColor,
                            highlightColor = highlightColor,
                        ),
            )
            Spacer(modifier = Modifier.size(4.dp))
            Box(
                modifier =
                    Modifier
                        .width(110.dp)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(
                            progressState = progressState,
                            baseColor = baseColor,
                            highlightColor = highlightColor,
                        ),
            )
        }
        Box(
            modifier =
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .shimmerEffect(
                        progressState = progressState,
                        baseColor = baseColor,
                        highlightColor = highlightColor,
                    ),
        )
    }
}

/**
 * Spec typography roles for settings (ENC-418): each property builds the
 * role's [TextStyle] from the spec scale exactly as the bridge's
 * `TypographyResolver.style()` does — same family, weight, size, leading,
 * and letter spacing — so rendering is unchanged in both families while
 * reads go through `EnclaveThemeAccessor.spec.typography` instead of the
 * Material bridge. `:core:ui` exposes no public spec role → [TextStyle]
 * helper, so the mirror lives here rather than duplicating it per call site.
 */
internal fun EnclaveTypography.textStyleOf(role: EnclaveTextStyleSpec): TextStyle =
    TextStyle(
        fontFamily = uiFontFamily,
        fontWeight = role.fontWeight,
        fontSize = role.fontSize,
        lineHeight = role.lineHeight,
        letterSpacing = role.letterSpacing,
    )

internal val EnclaveTypography.bodyLarge: TextStyle
    get() = textStyleOf(scale.bodyLarge)

internal val EnclaveTypography.bodyMedium: TextStyle
    get() = textStyleOf(scale.bodyMedium)

internal val EnclaveTypography.bodySmall: TextStyle
    get() = textStyleOf(scale.bodySmall)

internal val EnclaveTypography.titleLarge: TextStyle
    get() = textStyleOf(scale.titleLarge)

internal val EnclaveTypography.titleMedium: TextStyle
    get() = textStyleOf(scale.titleMedium)

internal val EnclaveTypography.titleSmall: TextStyle
    get() = textStyleOf(scale.titleSmall)

internal val EnclaveTypography.labelLarge: TextStyle
    get() = textStyleOf(scale.labelLarge)

internal val EnclaveTypography.labelMedium: TextStyle
    get() = textStyleOf(scale.labelMedium)

internal val EnclaveTypography.labelSmall: TextStyle
    get() = textStyleOf(scale.labelSmall)
