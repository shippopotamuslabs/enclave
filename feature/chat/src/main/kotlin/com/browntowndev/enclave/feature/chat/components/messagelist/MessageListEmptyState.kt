package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCard
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackPromptUi
import com.browntowndev.enclave.core.ui.component.download.InFeaturePackOfferKindUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveButtonShadowOffset
import com.browntowndev.enclave.core.ui.component.enclave.enclaveShadowColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.CHAT_UNCONFIGURED_BODY
import com.browntowndev.enclave.feature.chat.CHAT_UNCONFIGURED_CTA
import com.browntowndev.enclave.feature.chat.CHAT_UNCONFIGURED_TITLE
import com.browntowndev.enclave.feature.chat.R

@Composable
internal fun MessageListEmptyState(modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.fillMaxSize(),
    ) {
        Image(
            painter = painterResource(R.drawable.enclave_icon),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier =
                Modifier
                    .width(123.dp)
                    .height(160.dp),
        )
        Text(
            text = "Welcome to your Enclave",
            style = EnclaveThemeAccessor.spec.typography.headlineSmall,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
    }
}

@Composable
internal fun UnconfiguredChatState(
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
    optionalPackPrompt: InFeatureOptionalPackPromptUi? = null,
    onDownloadOptionalPack: () -> Unit = {},
    onDeclineOptionalPack: () -> Unit = {},
) {
    Box(
        modifier = modifier.fillMaxSize(),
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
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
            Text(
                text = CHAT_UNCONFIGURED_TITLE,
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            Text(
                text = CHAT_UNCONFIGURED_BODY,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textMuted,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
            EnclavePrimaryButton(
                text = CHAT_UNCONFIGURED_CTA,
                icon = Icons.Default.Settings,
                onClick = onNavigateToSettings,
                modifier = Modifier.widthIn(max = 260.dp),
            )
            if (
                optionalPackPrompt != null &&
                optionalPackPrompt.kind == InFeaturePackOfferKindUi.OFFER_DOWNLOAD
            ) {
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
}
