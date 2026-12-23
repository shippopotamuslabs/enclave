package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.R

@Composable
internal fun MediaCard(
    uris: List<String>,
    mediaTypes: List<String>,
    prompts: List<String>,
    onClick: (uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var loadError by remember { mutableStateOf(false) }
    val primaryUri = uris.firstOrNull() ?: ""
    val primaryType = mediaTypes.firstOrNull()
    val count = uris.size

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .height(110.dp)
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.5f),
                    borderColor = enclaveBorderColor(),
                    shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.largeCorner),
                ).clickable { if (!loadError) onClick(uris, mediaTypes, prompts) }
                .padding(12.dp),
    ) {
        MediaThumbnail(
            loadError = loadError,
            primaryUri = primaryUri,
            count = count,
            onError = { loadError = true },
        )

        Spacer(modifier = Modifier.width(16.dp))

        MediaCardBody(
            loadError = loadError,
            primaryType = primaryType,
            count = count,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun MediaThumbnail(
    loadError: Boolean,
    primaryUri: String,
    count: Int,
    onError: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(width = 80.dp, height = 80.dp)
                .clip(RoundedCornerShape(EnclaveThemeAccessor.shapes.mediumCorner))
                .background(EnclaveThemeAccessor.colors.surfaceRaised),
        contentAlignment = Alignment.Center,
    ) {
        if (loadError) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "Deleted",
                tint = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.size(32.dp),
            )
        } else {
            coil3.compose.AsyncImage(
                model = primaryUri,
                contentDescription = "Generated media",
                modifier = Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                onError = { onError() },
                error = painterResource(R.drawable.enclave_icon),
            )

            if (count > 1) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(
                                EnclaveThemeAccessor.colors.mediaStage
                                    .copy(alpha = 0.4f),
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "+${count - 1}",
                        style =
                            EnclaveThemeAccessor.spec.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = EnclaveThemeAccessor.colors.onMedia,
                            ),
                    )
                }
            }
        }
    }
}

internal fun mediaTypeLabel(primaryType: String?): String =
    when (primaryType) {
        "VIDEO" -> "Video"
        "MUSIC" -> "Audio"
        else -> "Image"
    }

internal fun mediaCardTitle(
    loadError: Boolean,
    primaryType: String?,
    count: Int,
): String =
    if (loadError) {
        "Media Missing"
    } else {
        val typeLabel = mediaTypeLabel(primaryType)
        if (count > 1) "$count ${typeLabel}s Generated" else "Generated $typeLabel"
    }

@Composable
internal fun MediaCardBody(
    loadError: Boolean,
    primaryType: String?,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
    ) {
        Text(
            text = mediaCardTitle(loadError, primaryType, count),
            style =
                EnclaveThemeAccessor.spec.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                ),
            color = if (loadError) EnclaveThemeAccessor.colors.error else EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = if (loadError) "Deleted from storage" else "Available in Studio",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
        )

        Spacer(modifier = Modifier.weight(1f))

        if (!loadError) {
            MediaCardCta()
        }
    }
}

@Composable
internal fun MediaCardCta() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Open in Studio",
            style = EnclaveThemeAccessor.spec.typography.labelMedium,
            color = EnclaveThemeAccessor.colors.accent,
            fontWeight = FontWeight.SemiBold,
        )
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.accent,
            modifier = Modifier.size(16.dp),
        )
    }
}
