@file:Suppress("MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.onboarding.OnboardingPlanUi

/**
 * Plan step (ENC-588): shows the Enclave Cloud entitlement reading. Not
 * entitled users get a Subscribe action (web hop, owned by the route); the
 * refresh affordance covers webhook lag while the reactive listener updates
 * the state. Continuing without a plan keeps local mode available.
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun PlanStep(
    planState: OnboardingPlanUi,
    isRefreshingPlan: Boolean,
    onSubscribeClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PlanHeader()
            PlanBody(
                planState = planState,
                isRefreshingPlan = isRefreshingPlan,
                onSubscribeClick = onSubscribeClick,
                onRefreshClick = onRefreshClick,
            )
        }
        PlanBottomBar(
            planState = planState,
            onNext = onNext,
            onPrevious = onPrevious,
        )
    }
}

@Composable
private fun PlanHeader() {
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        text = "YOUR PLAN",
        style =
            EnclaveThemeAccessor.spec.typography.headlineSmall.copy(
                fontWeight = FontWeight.Black,
                letterSpacing = EnclaveThemeAccessor.spec.typography.onboardingHeadingLetterSpacing,
            ),
        color = EnclaveThemeAccessor.colors.accent,
    )
    Spacer(modifier = Modifier.height(12.dp))
    Text(
        text = "Enclave Cloud runs models for you, so you can chat right away without downloading anything.",
        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
    Spacer(modifier = Modifier.height(24.dp))
}

@Composable
private fun PlanBody(
    planState: OnboardingPlanUi,
    isRefreshingPlan: Boolean,
    onSubscribeClick: () -> Unit,
    onRefreshClick: () -> Unit,
) {
    EnclavePanel(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
        ) {
            when (planState) {
                OnboardingPlanUi.ENTITLED -> {
                    PlanTitle(text = "Enclave Cloud is included")
                    PlanBodyText(text = "Your plan covers Enclave Cloud models. Tap Continue and start chatting.")
                }
                OnboardingPlanUi.NOT_ENTITLED -> {
                    PlanTitle(text = "Subscribe to Enclave Cloud")
                    PlanBodyText(
                        text =
                            "Subscribe to use Enclave Cloud models, or continue and set up local models later in Settings.",
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    EnclavePrimaryButton(text = "SUBSCRIBE", onClick = onSubscribeClick)
                    Spacer(modifier = Modifier.height(8.dp))
                    PlanRefreshRow(isRefreshingPlan = isRefreshingPlan, onRefreshClick = onRefreshClick)
                }
                OnboardingPlanUi.SIGNED_OUT -> {
                    PlanTitle(text = "Sign-in needed for Enclave Cloud")
                    PlanBodyText(
                        text =
                            "You skipped sign-in, so Enclave Cloud is not available yet. " +
                                "Continue to set up local models, or go back and sign in.",
                    )
                }
                OnboardingPlanUi.UNKNOWN -> {
                    Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                        EnclaveCircularProgressIndicator()
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    PlanBodyText(text = "Checking your plan…")
                    Spacer(modifier = Modifier.height(8.dp))
                    PlanRefreshRow(isRefreshingPlan = isRefreshingPlan, onRefreshClick = onRefreshClick)
                }
            }
        }
    }
}

@Composable
private fun PlanRefreshRow(
    isRefreshingPlan: Boolean,
    onRefreshClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = if (isRefreshingPlan) "Checking…" else "Just subscribed? It can take a moment.",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        EnclaveTextButton(
            text = "Refresh",
            onClick = onRefreshClick,
            enabled = !isRefreshingPlan,
        )
    }
}

@Composable
private fun PlanTitle(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = EnclaveThemeAccessor.colors.textPrimary,
    )
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun PlanBodyText(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}

@Composable
private fun PlanBottomBar(
    planState: OnboardingPlanUi,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnclaveSecondaryButton(
            text = "BACK",
            onClick = onPrevious,
            modifier = Modifier.weight(1f),
        )
        EnclavePrimaryButton(
            text =
                if (planState == OnboardingPlanUi.ENTITLED) {
                    "CONTINUE"
                } else {
                    "CONTINUE WITHOUT ENCLAVE CLOUD"
                },
            onClick = onNext,
            modifier = Modifier.weight(1.5f),
        )
    }
}

@Preview(name = "PlanStep — Light", showBackground = true)
@Composable
internal fun PlanStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        PlanStep(
            planState = OnboardingPlanUi.NOT_ENTITLED,
            isRefreshingPlan = false,
            onSubscribeClick = {},
            onRefreshClick = {},
            onNext = {},
            onPrevious = {},
        )
    }
}

@Preview(name = "PlanStep — Dark", showBackground = true)
@Composable
internal fun PlanStepDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        PlanStep(
            planState = OnboardingPlanUi.ENTITLED,
            isRefreshingPlan = false,
            onSubscribeClick = {},
            onRefreshClick = {},
            onNext = {},
            onPrevious = {},
        )
    }
}
