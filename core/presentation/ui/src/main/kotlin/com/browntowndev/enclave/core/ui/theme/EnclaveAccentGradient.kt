package com.browntowndev.enclave.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.SpanStyle

/**
 * The one sanctioned gradient in the app (ENC-1375, UI_DESIGN_SPEC §3 C17):
 * the indigo [EnclaveColors.accentGradientStart] →
 * [EnclaveColors.accentGradientEnd] horizontal ramp as a text [SpanStyle],
 * shared by the paywall headline and the onboarding Media headline so both
 * render from one definition. Colors are spec roles only — never raw hex
 * at call sites.
 */
@Composable
fun accentGradientSpanStyle(): SpanStyle {
    val colors = EnclaveThemeAccessor.colors
    return SpanStyle(
        brush =
            Brush.horizontalGradient(
                listOf(colors.accentGradientStart, colors.accentGradientEnd),
            ),
    )
}
