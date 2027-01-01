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
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
fun CompletionStep(
    isSaving: Boolean,
    saveError: String?,
    onCompleteOnboarding: () -> Unit,
    onPrevious: () -> Unit,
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
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            // ENC-1376: FULL flow segment 4 of 4.
            OnboardingTimelineBar(OnboardingTimelineStep.COMPLETION)
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
            // ENC-1456: paywall/media header pattern. The former panel
            // title ("Enclave is Ready") now lives in the headline, so the
            // panel below keeps only the promise copy, which ENC-1455
            // guarantees.
            OnboardingStepHeader(
                eyebrow = "YOU'RE ALL SET",
                headlineLine1 = "Enclave is",
                headlineLine2 = "ready.",
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
            CompletionPanel()
            CompletionSaveError(saveError = saveError)
        }

        // Bottom Navigation Bar
        CompletionBottomBar(
            isSaving = isSaving,
            saveError = saveError,
            onCompleteOnboarding = onCompleteOnboarding,
            onPrevious = onPrevious,
        )
    }
}

@Composable
private fun CompletionPanel() {
    // ENC-1456: spec panel (filled, borderless, extraLarge corner).
    EnclavePanel(
        shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraLargeCorner),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = "Tap below to complete configuration and start chatting privately.",
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.padding(ShippopotamusSpacing.s16),
        )
    }
}

@Composable
private fun CompletionSaveError(saveError: String?) {
    saveError?.let {
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        Text(
            text = it,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.error,
            modifier = Modifier.padding(horizontal = ShippopotamusSpacing.s4),
        )
    }
}

@Composable
private fun CompletionBottomBar(
    isSaving: Boolean,
    saveError: String?,
    onCompleteOnboarding: () -> Unit,
    onPrevious: () -> Unit,
) {
    if (isSaving) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            EnclaveCircularProgressIndicator()
        }
    } else {
        // ENC-1455: a save error turns the primary action into the retry;
        // the completion coordinator re-runs only the failed setup wait on
        // a visibility timeout.
        OnboardingStepBottomBar(
            onPrevious = onPrevious,
            forwardAction =
                OnboardingForwardAction(
                    text = if (saveError == null) "Start chatting" else "Retry",
                    onClick = onCompleteOnboarding,
                ),
        )
    }
}

@Preview(name = "CompletionStep — Light", showBackground = true)
@Composable
internal fun CompletionStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        CompletionStep(
            isSaving = false,
            saveError = null,
            onCompleteOnboarding = {},
            onPrevious = {},
        )
    }
}

@Preview(name = "CompletionStep — Dark", showBackground = true)
@Composable
internal fun CompletionStepDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        CompletionStep(
            isSaving = false,
            saveError = "An error occurred",
            onCompleteOnboarding = {},
            onPrevious = {},
        )
    }
}
