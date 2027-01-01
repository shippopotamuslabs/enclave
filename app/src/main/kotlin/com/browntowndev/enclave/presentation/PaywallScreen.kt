package com.browntowndev.enclave.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentOption
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveTokens
import com.browntowndev.enclave.core.ui.theme.ShippopotamusComponentMetrics
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

// ENC-1375 (LongParameterList, 7 params): Compose hoisting — parameters are this composable's state/callback surface plus the pricing config and modifier; grouping rejected: a holder would scatter the surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun PaywallScreen(
    uiState: PaywallUiState,
    onSubscribeClick: () -> Unit,
    onSignOutClick: () -> Unit,
    onBillingPeriodSelected: (PaywallBillingPeriod) -> Unit,
    onRefreshStatusClick: () -> Unit,
    pricing: PaywallPricing = PaywallPricing.DEFAULT,
    modifier: Modifier = Modifier,
) {
    val colors = EnclaveThemeAccessor.colors
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.surfaceBase)
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = ShippopotamusSpacing.s24, bottom = ShippopotamusSpacing.s16),
        ) {
            PaywallHeader()
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
            PaywallValueCard()
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
            PaywallBillingControls(
                pricing = pricing,
                period = uiState.billingPeriod,
                onBillingPeriodSelected = onBillingPeriodSelected,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
            PaywallSubscribeSection(
                uiState = uiState,
                pricing = pricing,
                onSubscribeClick = onSubscribeClick,
                onRefreshStatusClick = onRefreshStatusClick,
            )
        }
        PaywallFooter(onSignOutClick = onSignOutClick, enabled = !uiState.isStartingCheckout)
    }
}

@Composable
private fun PaywallHeader() {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    Text(
        text = "ENCLAVE CLOUD",
        style =
            typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = EnclaveTokens.sectionHeaderLetterSpacing,
            ),
        color = colors.accent,
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
    Text(
        text = "Every model.",
        style = typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
        color = colors.textPrimary,
    )
    Text(
        text =
            buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        brush =
                            Brush.horizontalGradient(
                                listOf(colors.accentGradientStart, colors.accentGradientEnd),
                            ),
                    ),
                ) {
                    append("Ready to run.")
                }
            },
        style = typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
        color = colors.textPrimary,
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
    Text(
        text = "The full Enclave experience, running in the cloud — ready the moment you are.",
        style = typography.bodyLarge,
        color = colors.textMuted,
    )
}

private fun paywallSegmentOptions(pricing: PaywallPricing): List<EnclaveSegmentOption> =
    PaywallBillingPeriod.entries.map { period ->
        when (period) {
            PaywallBillingPeriod.MONTHLY -> EnclaveSegmentOption(label = "Monthly")
            PaywallBillingPeriod.YEARLY ->
                EnclaveSegmentOption(
                    label = "Yearly",
                    trailingChipLabel = pricing.saveChipLabel(),
                )
        }
    }

private fun paywallRecapText(
    pricing: PaywallPricing,
    period: PaywallBillingPeriod,
): String =
    when (period) {
        PaywallBillingPeriod.MONTHLY ->
            "Then ${pricing.monthlyPriceLabel()}/month. Cancel anytime."
        PaywallBillingPeriod.YEARLY ->
            "Then ${pricing.yearlyPriceLabel()}/year (${pricing.yearlyMonthlyPriceLabel()}/mo). Cancel anytime."
    }

private fun paywallPriceNote(
    pricing: PaywallPricing,
    period: PaywallBillingPeriod,
): String =
    when (period) {
        PaywallBillingPeriod.MONTHLY -> "Billed monthly.\nNo commitment."
        PaywallBillingPeriod.YEARLY -> "Billed ${pricing.yearlyPriceLabel()} once a year.\nBest value."
    }

@Composable
private fun PaywallBillingControls(
    pricing: PaywallPricing,
    period: PaywallBillingPeriod,
    onBillingPeriodSelected: (PaywallBillingPeriod) -> Unit,
) {
    val periods = PaywallBillingPeriod.entries
    EnclaveSegmentedControl(
        options = paywallSegmentOptions(pricing),
        selectedIndex = periods.indexOf(period),
        onOptionSelected = { index -> periods.getOrNull(index)?.let(onBillingPeriodSelected) },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
    PaywallPriceBlock(pricing = pricing, period = period)
}

@Composable
private fun PaywallPriceBlock(
    pricing: PaywallPricing,
    period: PaywallBillingPeriod,
) {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    val priceLabel =
        when (period) {
            PaywallBillingPeriod.MONTHLY -> pricing.monthlyPriceLabel()
            PaywallBillingPeriod.YEARLY -> pricing.yearlyMonthlyPriceLabel()
        }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = priceLabel,
            style = typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
        )
        Text(
            text = "/month",
            style = typography.bodyMedium,
            color = colors.textMuted,
            modifier = Modifier.padding(start = ShippopotamusSpacing.s4, bottom = ShippopotamusSpacing.s4),
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = paywallPriceNote(pricing, period),
            style = typography.bodySmall,
            color = colors.textMuted,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun PaywallSubscribeSection(
    uiState: PaywallUiState,
    pricing: PaywallPricing,
    onSubscribeClick: () -> Unit,
    onRefreshStatusClick: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    EnclavePrimaryButton(
        text = if (uiState.isStartingCheckout) "Starting checkout…" else "Subscribe",
        onClick = onSubscribeClick,
        enabled = !uiState.isStartingCheckout,
        modifier = Modifier.height(ShippopotamusComponentMetrics.buttonHeightLarge),
    )
    uiState.errorMessage?.let { message ->
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
        Text(
            text = message,
            style = typography.bodyMedium,
            color = colors.error,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
    // ENC-1375: while Yearly is blocked, the recap slot carries the
    // block reason immediately (not only after a Subscribe tap).
    val blockReason = uiState.yearlyBlockReason
    Text(
        text = blockReason ?: paywallRecapText(pricing, uiState.billingPeriod),
        style = typography.bodySmall,
        color = if (blockReason != null) colors.error else colors.textMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    PaywallRefreshRow(
        enabled = !uiState.isStartingCheckout,
        onRefreshStatusClick = onRefreshStatusClick,
    )
}

@Composable
private fun PaywallRefreshRow(
    enabled: Boolean,
    onRefreshStatusClick: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Just subscribed?",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = colors.textMuted,
            maxLines = 1,
            softWrap = false,
        )
        EnclaveTextButton(
            text = "Refresh status",
            onClick = onRefreshStatusClick,
            enabled = enabled,
            color = colors.accent,
        )
    }
}

@Composable
private fun PaywallFooter(
    onSignOutClick: () -> Unit,
    enabled: Boolean,
) {
    val colors = EnclaveThemeAccessor.colors
    // ENC-1375: Back leaves the gate by signing out (ENC-1450 routing to
    // sign-in); the legal row is static text, as on the old screen.
    EnclaveTextButton(
        text = "Back",
        onClick = onSignOutClick,
        enabled = enabled,
        color = colors.textMuted,
    )
    Text(
        text = "Terms · Privacy · Restore purchases",
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = colors.textMuted,
        textAlign = TextAlign.Center,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = ShippopotamusSpacing.s24),
    )
}
