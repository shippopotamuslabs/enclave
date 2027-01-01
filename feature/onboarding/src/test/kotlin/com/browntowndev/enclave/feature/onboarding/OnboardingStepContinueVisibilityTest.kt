package com.browntowndev.enclave.feature.onboarding

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.onboarding.steps.PlanStep
import com.browntowndev.enclave.feature.onboarding.steps.PlanStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.SignInStep
import com.browntowndev.enclave.feature.onboarding.steps.SignInStepCallbacks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1451 (C6): the CONTINUE affordance exists only on the entitled /
 * signed-in paths. Signed-out sign-in and every non-entitled plan state
 * render no CONTINUE node; the entitled paths render it and fire onNext.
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
                    planState = state,
                    isRefreshingPlan = false,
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

        composeExtension.onNodeWithText("CONTINUE").assertDoesNotExist()
        composeExtension.onNodeWithText("BACK").assertIsDisplayed()
    }

    @Test
    fun signedInSignIn_continueExistsAndFiresOnNext() {
        val clicks = mutableListOf<Unit>()
        setSignInContent(OnboardingSignInUi.SIGNED_IN) { clicks.add(Unit) }

        composeExtension.onNodeWithText("CONTINUE").assertIsDisplayed().performClick()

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
    }

    @Test
    fun entitledPlan_continueExistsAndFiresOnNext() {
        val clicks = mutableListOf<Unit>()
        setPlanContent(OnboardingPlanUi.ENTITLED) { clicks.add(Unit) }

        composeExtension.onNodeWithText("CONTINUE").assertIsDisplayed().performClick()

        assertEquals(1, clicks.size)
    }
}
