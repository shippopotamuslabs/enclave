package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveTokens
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.core.ui.theme.accentGradientSpanStyle

/**
 * Shared onboarding step header (ENC-1456): letterspaced accent eyebrow,
 * two-line headline, and an optional muted subcopy. Line 1 is textPrimary.
 * Line 2 is solid accent by default; [useGradientLine2] opts into the
 * shared accent gradient. The gradient stays inside the C17 waived scope
 * (UI_DESIGN_SPEC §3 / AGENTS.md §1: paywall + onboarding media only), so
 * only the media step passes the opt-in; welcome, sign-in, and completion
 * render line 2 in solid accent.
 */
// ENC-1456 (LongParameterList, 6 params): Compose hoisting: parameters are
// this composable's text surface plus the gradient opt-in and modifier;
// grouping the eyebrow/headline/subcopy strings into a holder would scatter
// the call-site literals reviewers must read against the goldens.
@Suppress("LongParameterList")
@Composable
internal fun OnboardingStepHeader(
    eyebrow: String,
    headlineLine1: String,
    headlineLine2: String,
    subcopy: String? = null,
    useGradientLine2: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    Column(modifier = modifier) {
        Text(
            text = eyebrow,
            style =
                typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = EnclaveTokens.sectionHeaderLetterSpacing,
                ),
            color = colors.accent,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
        Text(
            text = headlineLine1,
            style = typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
        )
        if (useGradientLine2) {
            Text(
                text =
                    buildAnnotatedString {
                        withStyle(accentGradientSpanStyle()) {
                            append(headlineLine2)
                        }
                    },
                style = typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
            )
        } else {
            Text(
                text = headlineLine2,
                style = typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.accent,
            )
        }
        subcopy?.let { text ->
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            Text(
                text = text,
                style = typography.bodyLarge,
                color = colors.textMuted,
            )
        }
    }
}
