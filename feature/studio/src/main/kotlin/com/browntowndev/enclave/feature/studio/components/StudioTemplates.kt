package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.R
import com.browntowndev.enclave.feature.studio.StudioTemplateUi

@Composable
fun StudioTemplateRow(
    templates: List<StudioTemplateUi>,
    selectedTemplateId: String?,
    onTemplateSelected: (StudioTemplateUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 4.dp),
    ) {
        items(templates, key = { template -> template.id }, contentType = { "studio_template" }) { template ->
            TemplateChip(
                template = template,
                isSelected = template.id == selectedTemplateId,
                onClick = { onTemplateSelected(template) },
            )
        }
    }
}

@Composable
fun TemplateChip(
    template: StudioTemplateUi,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val imageModel =
        remember(template.exampleUri) {
            when (template.exampleUri) {
                "cyberpunk" -> R.drawable.cyberpunk
                "oil_painting" -> R.drawable.oil_painting
                "anime" -> R.drawable.anime
                "cinematic" -> R.drawable.cinematic
                else -> template.exampleUri.takeIf { it.isNotEmpty() }
            }
        }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            modifier
                .width(80.dp)
                .clickable(onClick = onClick),
    ) {
        Box(
            modifier =
                Modifier
                    .size(64.dp)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .border(
                        width = EnclaveThemeAccessor.spec.surfacePolicy.outlinedBorderWidth,
                        color = if (isSelected) EnclaveThemeAccessor.colors.accent else enclaveBorderColor(),
                        shape = EnclaveThemeAccessor.shapes.panel,
                    ),
        ) {
            AsyncImage(
                model = imageModel,
                contentDescription = template.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            if (isSelected) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(EnclaveThemeAccessor.colors.accent.copy(alpha = 0.2f)),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = template.name,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            color = if (isSelected) EnclaveThemeAccessor.colors.accent else EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
        )
    }
}
