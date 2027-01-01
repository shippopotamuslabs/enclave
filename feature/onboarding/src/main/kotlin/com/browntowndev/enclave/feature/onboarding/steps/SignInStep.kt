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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.GoogleSignInButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.onboarding.OnboardingSignInUi

/** Sign-in step (ENC-588, ENC-1451): required Google sign-in. Continue shows only once signed in. */
@Composable
fun SignInStep(
    signInState: OnboardingSignInUi,
    signInError: String?,
    callbacks: SignInStepCallbacks,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(
                    horizontal = EnclaveThemeAccessor.screenHorizontalPadding,
                    vertical = ShippopotamusSpacing.s24,
                ),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // ENC-1376: FULL flow segment 1 of 4.
            OnboardingTimelineBar(OnboardingTimelineStep.SIGN_IN)
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
            // ENC-1456: paywall/media header pattern. The subcopy swaps
            // "unlock" for "use" per gospel voice (banned verb cosplay);
            // meaning is unchanged.
            OnboardingStepHeader(
                eyebrow = "SIGN IN",
                headlineLine1 = "One account.",
                headlineLine2 = "Every device.",
                subcopy = "Sign in to sync your chats and models across devices and use Enclave Cloud.",
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
            SignInBody(
                signInState = signInState,
                signInError = signInError,
                onSignInClick = callbacks.onSignInClick,
            )
        }
        SignInBottomBar(
            signInState = signInState,
            onNext = callbacks.onNext,
            onPrevious = callbacks.onPrevious,
        )
    }
}

@Composable
private fun SignInBody(
    signInState: OnboardingSignInUi,
    signInError: String?,
    onSignInClick: () -> Unit,
) {
    // ENC-1456: spec panel (filled, borderless, extraLarge corner).
    EnclavePanel(
        shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraLargeCorner),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(ShippopotamusSpacing.s16),
        ) {
            when (signInState) {
                OnboardingSignInUi.SIGNED_IN -> {
                    Text(
                        text = "You're signed in",
                        style =
                            EnclaveThemeAccessor.spec.typography.titleMedium
                                .copy(fontWeight = FontWeight.Bold),
                        color = EnclaveThemeAccessor.colors.textPrimary,
                    )
                    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
                    Text(
                        text = "Tap Continue to see your Enclave Cloud plan.",
                        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
                OnboardingSignInUi.SIGNING_IN -> {
                    Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                        EnclaveCircularProgressIndicator()
                    }
                    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
                    Text(
                        text = "Signing you in…",
                        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
                OnboardingSignInUi.SIGNED_OUT -> {
                    GoogleSignInButton(onClick = onSignInClick)
                    signInError?.let { error ->
                        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
                        Text(
                            text = error,
                            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                            color = EnclaveThemeAccessor.colors.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInBottomBar(
    signInState: OnboardingSignInUi,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    // ENC-1456: Continue shows only once signed in (ENC-1451); the Google
    // button in the panel stays the brand-spec sign-in action signed out.
    OnboardingStepBottomBar(
        onPrevious = onPrevious,
        forwardAction =
            if (signInState == OnboardingSignInUi.SIGNED_IN) {
                OnboardingForwardAction(text = "Continue", onClick = onNext)
            } else {
                null
            },
        previousEnabled = signInState != OnboardingSignInUi.SIGNING_IN,
    )
}

@Preview(name = "SignInStep — Light", showBackground = true)
@Composable
internal fun SignInStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        SignInStep(
            signInState = OnboardingSignInUi.SIGNED_OUT,
            signInError = null,
            callbacks =
                SignInStepCallbacks(
                    onSignInClick = {},
                    onNext = {},
                    onPrevious = {},
                ),
        )
    }
}

@Preview(name = "SignInStep — Dark", showBackground = true)
@Composable
internal fun SignInStepDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        SignInStep(
            signInState = OnboardingSignInUi.SIGNED_IN,
            signInError = null,
            callbacks =
                SignInStepCallbacks(
                    onSignInClick = {},
                    onNext = {},
                    onPrevious = {},
                ),
        )
    }
}
