package com.browntowndev.enclave.feature.onboarding

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.onboarding.steps.PlanStep
import com.browntowndev.enclave.feature.onboarding.steps.PlanStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.PlanStepUiState
import com.browntowndev.enclave.feature.onboarding.steps.SignInStep
import com.browntowndev.enclave.feature.onboarding.steps.SignInStepCallbacks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1451 (C6), ENC-1456 labels: the Continue affordance exists only on
 * the entitled / signed-in paths. Sign-in labels are sentence case
 * ("Continue" / "Back"); the untouched plan step keeps "CONTINUE".
 * Signed-out sign-in and every non-entitled plan state render no Continue
 * node; the entitled paths render it and fire onNext.
 */
@ExtendWith(RobolectricExtension::class)
class OnboardingStepContinueVisibilityTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private fun setSignInContent(state: OnboardingSignInUi, onNext: () -> Unit) {
        composeExtension.setContent {
            EnclaveTheme {
                SignInStep(
                    signInState = state,
                    signInError = null,
                    callbacks =
                        SignInStepCallbacks(
                            onSignInClick = {},
                            onNext = onNext,
                            onPrevious = {},
                        ),
                )
            }
        }
    }

    private fun setPlanContent(state: OnboardingPlanUi, onNext: () -> Unit) {
        if (state == OnboardingPlanUi.UNKNOWN || state == OnboardingPlanUi.SIGNED_OUT) {
            // The checking body spins forever; hold the test clock still.
            composeExtension.mainClock.autoAdvance = false
        }
        composeExtension.setContent {
            EnclaveTheme {
                PlanStep(
                    state =
                        PlanStepUiState(
                            planState = state,
                            isRefreshingPlan = false,
                            isStartingCheckout = false,
                            checkoutErrorMessage = null,
                        ),
                    callbacks =
                        PlanStepCallbacks(
                            onSubscribeClick = {},
                            onRefreshClick = {},
                            onNext = onNext,
                            onPrevious = {},
                        ),
                )
            }
        }
    }

    @Test
    fun signedOutSignIn_hasNoContinueNode() {
        setSignInContent(OnboardingSignInUi.SIGNED_OUT) {}

        composeExtension.onNodeWithText("Continue").assertDoesNotExist()
        composeExtension.onNodeWithText("Back").assertIsDisplayed()
    }

    @Test
    fun signedInSignIn_continueExistsAndFiresOnNext() {
        val clicks = mutableListOf<Unit>()
        setSignInContent(OnboardingSignInUi.SIGNED_IN) { clicks.add(Unit) }

        composeExtension.onNodeWithText("Continue").assertIsDisplayed().performClick()

        assertEquals(1, clicks.size)
    }

    @Test
    fun notEntitledPlan_hasNoContinueNode() {
        setPlanContent(OnboardingPlanUi.NOT_ENTITLED) {}

        composeExtension.onNodeWithText("CONTINUE").assertDoesNotExist()
        composeExtension.onNodeWithText("SUBSCRIBE").assertIsDisplayed()
    }

    @Test
    fun signedOutPlan_hasNoContinueNode() {
        setPlanContent(OnboardingPlanUi.SIGNED_OUT) {}

        composeExtension.onNodeWithText("CONTINUE").assertDoesNotExist()
    }

    @Test
    fun unknownPlan_hasNoContinueNode() {
        setPlanContent(OnboardingPlanUi.UNKNOWN) {}

        composeExtension.onNodeWithText("CONTINUE").assertDoesNotExist()
        composeExtension.onNodeWithText("Checking your plan…").assertIsDisplayed()
    }

    @Test
    fun errorPlan_hasNoContinueNodeAndShowsErrorBody() {
        setPlanContent(OnboardingPlanUi.ERROR) {}

        composeExtension.onNodeWithText("CONTINUE").assertDoesNotExist()
        composeExtension.onNodeWithText("SUBSCRIBE").assertDoesNotExist()
        composeExtension.onNodeWithText("Could not check your plan").assertIsDisplayed()
        composeExtension.onNodeWithText("Tap Refresh and try again.").assertIsDisplayed()
        composeExtension.onNodeWithText("Refresh").assertIsDisplayed()
    }

    @Test
    fun entitledPlan_continueExistsAndFiresOnNext() {
        val clicks = mutableListOf<Unit>()
        setPlanContent(OnboardingPlanUi.ENTITLED) { clicks.add(Unit) }

        composeExtension.onNodeWithText("CONTINUE").assertIsDisplayed().performClick()

        assertEquals(1, clicks.size)
    }
}
