package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusPalette
import com.browntowndev.enclave.core.ui.theme.ShippopotamusPaletteLight

/** Pending steer above the field. Edit returns the text. Remove retracts it. Gone after consume. */
@Composable
internal fun PendingSteerChip(
    text: String,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = EnclaveThemeAccessor.spec
    val surface2 = if (spec.dark) ShippopotamusPalette.Surface2 else ShippopotamusPaletteLight.Surface2
    val tagColor = if (spec.dark) ShippopotamusPalette.TextTertiary else ShippopotamusPaletteLight.TextTertiary
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
                .clip(RoundedCornerShape(EnclaveThemeAccessor.shapes.largeCorner))
                .background(surface2)
                .padding(start = 14.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = "Pending",
            color = tagColor,
            style = spec.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(top = 2.dp, end = 8.dp),
        )
        Text(
            text = text,
            color = spec.colors.textPrimary,
            style = spec.typography.bodyMedium,
            modifier =
                Modifier
                    .weight(1f)
                    .heightIn(max = 60.dp)
                    .verticalScroll(rememberScrollState()),
        )
        SteerChipAction(icon = Icons.Filled.Edit, label = "Edit", tint = spec.colors.textMuted, onClick = onEdit)
        SteerChipAction(icon = Icons.Filled.Close, label = "Remove", tint = spec.colors.textMuted, onClick = onRemove)
    }
}

@Composable
private fun SteerChipAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(32.dp)
                .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
    }
}
