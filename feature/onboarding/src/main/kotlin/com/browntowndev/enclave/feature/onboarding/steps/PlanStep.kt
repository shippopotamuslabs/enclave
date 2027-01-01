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
 * Plan step (ENC-588, ENC-1451): shows the Enclave Cloud entitlement
 * reading. A subscription is required (ENC-1450), so forward navigation
 * shows only while entitled. Other states offer Subscribe or Refresh,
 * plus Back to sign-in. The refresh affordance covers webhook lag while
 * the reactive listener updates the state.
 */
@Composable
fun PlanStep(
    state: PlanStepUiState,
    callbacks: PlanStepCallbacks,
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
            // ENC-1376: FULL flow segment 2 of 4.
            OnboardingTimelineBar(OnboardingTimelineStep.PLAN)
            PlanHeader()
            PlanBody(
                state = state,
                onSubscribeClick = callbacks.onSubscribeClick,
                onRefreshClick = callbacks.onRefreshClick,
            )
        }
        PlanBottomBar(
            planState = state.planState,
            onNext = callbacks.onNext,
            onPrevious = callbacks.onPrevious,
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
    state: PlanStepUiState,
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
            when (state.planState) {
                OnboardingPlanUi.ENTITLED -> {
                    PlanTitle(text = "Enclave Cloud is included")
                    PlanBodyText(text = "Your plan covers Enclave Cloud models. Tap Continue and start chatting.")
                }
                OnboardingPlanUi.NOT_ENTITLED -> {
                    PlanTitle(text = "Subscribe to Enclave Cloud")
                    PlanBodyText(
                        text = "Subscribe to use Enclave Cloud models.",
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    EnclavePrimaryButton(
                        text = if (state.isStartingCheckout) "Starting checkout…" else "SUBSCRIBE",
                        onClick = onSubscribeClick,
                        enabled = !state.isStartingCheckout,
                    )
                    state.checkoutErrorMessage?.let { message ->
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = message,
                            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                            color = EnclaveThemeAccessor.colors.error,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    PlanRefreshRow(isRefreshingPlan = state.isRefreshingPlan, onRefreshClick = onRefreshClick)
                }
                OnboardingPlanUi.ERROR -> {
                    PlanTitle(text = "Could not check your plan")
                    PlanBodyText(text = "Tap Refresh and try again.")
                    Spacer(modifier = Modifier.height(16.dp))
                    PlanRefreshRow(isRefreshingPlan = state.isRefreshingPlan, onRefreshClick = onRefreshClick)
                }
                OnboardingPlanUi.SIGNED_OUT,
                OnboardingPlanUi.UNKNOWN -> {
                    Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                        EnclaveCircularProgressIndicator()
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    PlanBodyText(text = "Checking your plan…")
                    Spacer(modifier = Modifier.height(8.dp))
                    PlanRefreshRow(isRefreshingPlan = state.isRefreshingPlan, onRefreshClick = onRefreshClick)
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
        style =
            EnclaveThemeAccessor.spec.typography.titleMedium
                .copy(fontWeight = FontWeight.Bold),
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
        if (planState == OnboardingPlanUi.ENTITLED) {
            EnclavePrimaryButton(
                text = "CONTINUE",
                onClick = onNext,
                modifier = Modifier.weight(1.5f),
            )
        }
    }
}

@Preview(name = "PlanStep — Light", showBackground = true)
@Composable
internal fun PlanStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        PlanStep(
            state =
                PlanStepUiState(
                    planState = OnboardingPlanUi.NOT_ENTITLED,
                    isRefreshingPlan = false,
                    isStartingCheckout = false,
                    checkoutErrorMessage = null,
                ),
            callbacks =
                PlanStepCallbacks(
                    onSubscribeClick = {},
                    onRefreshClick = {},
                    onNext = {},
                    onPrevious = {},
                ),
        )
    }
}

@Preview(name = "PlanStep — Dark", showBackground = true)
@Composable
internal fun PlanStepDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        PlanStep(
            state =
                PlanStepUiState(
                    planState = OnboardingPlanUi.ENTITLED,
                    isRefreshingPlan = false,
                    isStartingCheckout = false,
                    checkoutErrorMessage = null,
                ),
            callbacks =
                PlanStepCallbacks(
                    onSubscribeClick = {},
                    onRefreshClick = {},
                    onNext = {},
                    onPrevious = {},
                ),
        )
    }
}
