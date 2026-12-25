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
import com.browntowndev.enclave.core.ui.component.enclave.GoogleSignInButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.onboarding.OnboardingSignInUi

/** Sign-in step (ENC-588): optional Google sign-in. Skipping keeps local mode working. */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun SignInStep(
    signInState: OnboardingSignInUi,
    signInError: String?,
    onSignInClick: () -> Unit,
    onContinueWithoutAccount: () -> Unit,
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
            SignInHeader()
            SignInBody(
                signInState = signInState,
                signInError = signInError,
                onSignInClick = onSignInClick,
            )
        }
        SignInBottomBar(
            signInState = signInState,
            onContinueWithoutAccount = onContinueWithoutAccount,
            onNext = onNext,
            onPrevious = onPrevious,
        )
    }
}

@Composable
private fun SignInHeader() {
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        text = "SIGN IN",
        style =
            EnclaveThemeAccessor.spec.typography.headlineSmall.copy(
                fontWeight = FontWeight.Black,
                letterSpacing = EnclaveThemeAccessor.spec.typography.onboardingHeadingLetterSpacing,
            ),
        color = EnclaveThemeAccessor.colors.accent,
    )
    Spacer(modifier = Modifier.height(12.dp))
    Text(
        text = "Sign in to sync your chats and models across devices and unlock Enclave Cloud.",
        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
    Spacer(modifier = Modifier.height(24.dp))
}

@Composable
private fun SignInBody(
    signInState: OnboardingSignInUi,
    signInError: String?,
    onSignInClick: () -> Unit,
) {
    EnclavePanel(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
        ) {
            when (signInState) {
                OnboardingSignInUi.SIGNED_IN -> {
                    Text(
                        text = "You're signed in",
                        style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = EnclaveThemeAccessor.colors.textPrimary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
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
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Signing you in…",
                        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
                OnboardingSignInUi.SIGNED_OUT -> {
                    GoogleSignInButton(onClick = onSignInClick)
                    signInError?.let { error ->
                        Spacer(modifier = Modifier.height(12.dp))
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
    onContinueWithoutAccount: () -> Unit,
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
        val isSigningIn = signInState == OnboardingSignInUi.SIGNING_IN
        EnclaveSecondaryButton(
            text = "BACK",
            onClick = onPrevious,
            modifier = Modifier.weight(1f),
            enabled = !isSigningIn,
        )
        if (signInState == OnboardingSignInUi.SIGNED_IN) {
            EnclavePrimaryButton(
                text = "CONTINUE",
                onClick = onNext,
                modifier = Modifier.weight(1.5f),
            )
        } else {
            EnclaveSecondaryButton(
                text = "Continue without an account",
                onClick = onContinueWithoutAccount,
                modifier = Modifier.weight(1.5f),
                enabled = !isSigningIn,
            )
        }
    }
}

@Preview(name = "SignInStep — Light", showBackground = true)
@Composable
internal fun SignInStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        SignInStep(
            signInState = OnboardingSignInUi.SIGNED_OUT,
            signInError = null,
            onSignInClick = {},
            onContinueWithoutAccount = {},
            onNext = {},
            onPrevious = {},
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
            onSignInClick = {},
            onContinueWithoutAccount = {},
            onNext = {},
            onPrevious = {},
        )
    }
}
