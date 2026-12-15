package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCard
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackPromptUi
import com.browntowndev.enclave.core.ui.component.download.InFeaturePackOfferKindUi
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveButtonShadowOffset
import com.browntowndev.enclave.core.ui.component.enclave.enclaveShadowColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
private fun StudioEmptyStateShell(
    iconTint: Color,
    topPadding: Dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .padding(top = topPadding),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = ShippopotamusSpacing.s32),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(72.dp)
                        .enclaveSurface(
                            backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                            borderColor = enclaveBorderColor(),
                            withShadow = true,
                            shadowColor = enclaveShadowColor(),
                            shadowOffset = enclaveButtonShadowOffset(),
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = iconTint,
                )
            }
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
            content()
        }
    }
}

@Composable
internal fun EmptyStudioState(
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
) {
    StudioEmptyStateShell(
        iconTint = EnclaveThemeAccessor.colors.accent,
        topPadding = topPadding,
        modifier = modifier,
    ) {
        Text(
            text = "No creations yet. Use the controls below to generate an image, video, or music track.",
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun UnconfiguredImageStudioState(
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
    optionalPackPrompt: InFeatureOptionalPackPromptUi? = null,
    onDownloadOptionalPack: () -> Unit = {},
    onDeclineOptionalPack: () -> Unit = {},
) {
    StudioEmptyStateShell(
        iconTint = EnclaveThemeAccessor.colors.textMuted,
        topPadding = topPadding,
        modifier = modifier,
    ) {
        Text(
            text = STUDIO_IMAGE_UNCONFIGURED_TITLE,
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Text(
            text = STUDIO_IMAGE_UNCONFIGURED_BODY,
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textMuted,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
        EnclavePrimaryButton(
            text = STUDIO_IMAGE_UNCONFIGURED_CTA,
            icon = Icons.Default.Settings,
            onClick = onNavigateToSettings,
            modifier = Modifier.widthIn(max = 260.dp),
        )
        if (optionalPackPrompt != null && optionalPackPrompt.kind == InFeaturePackOfferKindUi.OFFER_DOWNLOAD) {
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
            InFeatureOptionalPackCard(
                prompt = optionalPackPrompt,
                onDownload = onDownloadOptionalPack,
                onDecline = onDeclineOptionalPack,
                onRepair = {},
                onUnassign = {},
            )
        }
    }
}
