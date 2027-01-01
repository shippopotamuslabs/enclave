package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Small non-interactive status badge on the Material 3 [Surface] primitive
 * (ENC-1069): borderless filled treatment per UI_DESIGN_SPEC §2 (the former
 * spec border never drew under Tonal), so the surface carries
 * [containerColor]/[contentColor] with the primitive's tonal fill. The M3
 * `Badge` primitive is ancestor-attached (a dot/count overlaid on a sibling)
 * and cannot render this standalone labeled pill, so [Surface] is the
 * primitive. Defaults reproduce the former look exactly (`labelSmall`
 * semibold, panel shape, 8dp/4dp padding); ENC-1049 additive parameters
 * ([textStyle], [shape], [contentPadding]) let tight sites such as the
 * artifact-card badge adopt this component with parity. A non-null
 * [textStyle] renders verbatim (its weight wins); null keeps the default
 * `labelSmall` + semibold pairing.
 */
// ENC-1435 (LongParameterList): mirrors Surface container/content color, shape and padding contract
@Suppress("LongParameterList")
@Composable
fun EnclaveBadge(
    label: String,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    textStyle: TextStyle? = null,
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
    contentPadding: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    // ENC-1376: tight row badges (media override chips) cap the label at
    // one line; the default preserves the former unbounded wrap.
    maxLines: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(contentPadding),
            style = textStyle ?: MaterialTheme.typography.labelSmall,
            fontWeight = textStyle?.fontWeight ?: FontWeight.SemiBold,
            color = contentColor,
            maxLines = maxLines,
        )
    }
}
