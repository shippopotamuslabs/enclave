package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Spec-shaped surface on the Material 3 [Surface] primitive (ENC-1069):
 * [color]/[shape] pass through, content color derives via [contentColorFor],
 * and the border follows the spec policy (UI_DESIGN_SPEC §2) — borderless
 * filled by default; [outlined] draws the 1dp outline-role border
 * (`outlineVariant`, the bridge's `borderSubtle` tier) in [borderColor] when
 * given. A [Box] inside the primitive preserves the former `BoxScope`
 * content receiver. [withShadow] is retained for source compatibility; the
 * hard offset shadow drew only under the deleted Neo family, so the Material
 * wrapper ignores it. Census: the only production caller
 * (`SettingsCard`) passes neither [outlined] nor [withShadow]; the outlined
 * variant is exercised by the surface screenshot goldens.
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-1069 (UnusedParameter): withShadow retained for source compatibility; the Tonal filled treatment draws no hard shadow, so the Material wrapper ignores it.
@Suppress("LongParameterList", "UnusedParameter")
@Composable
fun EnclaveSurface(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
    borderColor: Color? = null,
    withShadow: Boolean = false,
    outlined: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val border =
        if (outlined) {
            BorderStroke(
                width = EnclaveThemeAccessor.surfacePolicy.outlinedBorderWidth,
                color = borderColor ?: MaterialTheme.colorScheme.outlineVariant,
            )
        } else {
            null
        }
    Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        contentColor = contentColorFor(color),
        border = border,
    ) {
        Box(content = content)
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSurfaceTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveSurface { }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSurfaceTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveSurface { }
    }
}
