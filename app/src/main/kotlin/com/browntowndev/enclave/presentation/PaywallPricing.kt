package com.browntowndev.enclave.presentation

import java.util.Locale
import kotlin.math.roundToInt

/** Billing period shown by the paywall segmented control (ENC-1375). */
enum class PaywallBillingPeriod {
    MONTHLY,
    YEARLY,
}

/**
 * Single paywall price source (ENC-1375). Lives in `:app` presentation
 * because only the paywall renders prices; onboarding never shows amounts.
 *
 * ROLLOUT INTEGRITY: [monthlyCents] MUST equal the amount of the live
 * Stripe price the checkout callable charges (`STRIPE_PRICE_ID`). No
 * client code can read the Stripe price, so this equality is verified
 * by a human at rollout (and pinned against accidental drift by
 * `PaywallPricingTest`); if they ever disagree, the paywall displays
 * one amount and charges another.
 *
 * BLOCKER: the backend exposes one Stripe price and the checkout
 * callable takes no plan parameter, so only Monthly can check out
 * today ([isYearlyAvailable] is false). The yearly amount below is the
 * approved-mockup placeholder; selling Yearly needs a Stripe yearly
 * price plus a `plan` parameter on the checkout callable, then
 * [isYearlyAvailable] flips to true. Until then the paywall blocks
 * Subscribe while Yearly is selected (see PaywallViewModel).
 * Amounts are integer cents so every rendered string derives from one
 * pair of numbers and the save percentage is computed, never typed.
 */
data class PaywallPricing(
    val monthlyCents: Int,
    val yearlyCents: Int,
    val isYearlyAvailable: Boolean = false,
) {
    /** Whole-percent saving of Yearly vs 12x Monthly, rounded. */
    val savePercent: Int
        get() {
            val yearAtMonthlyRate = monthlyCents * MONTHS_IN_YEAR
            if (yearAtMonthlyRate <= 0) return 0
            return ((yearAtMonthlyRate - yearlyCents).toDouble() / yearAtMonthlyRate * 100)
                .roundToInt()
                .coerceAtLeast(0)
        }

    /** Effective yearly cost per month, in cents (rounded). */
    val yearlyMonthlyCents: Int
        get() = (yearlyCents.toDouble() / MONTHS_IN_YEAR).roundToInt()

    fun monthlyPriceLabel(): String = formatCents(monthlyCents)

    fun yearlyPriceLabel(): String = formatCents(yearlyCents)

    fun yearlyMonthlyPriceLabel(): String = formatCents(yearlyMonthlyCents)

    fun saveChipLabel(): String = "Save $savePercent%"

    companion object {
        const val MONTHS_IN_YEAR = 12

        /** Approved-mockup placeholders ($12.99/mo, $79.99/yr); see BLOCKER above. */
        val DEFAULT = PaywallPricing(monthlyCents = 1299, yearlyCents = 7999)

        fun formatCents(cents: Int): String = String.format(Locale.US, "$%.2f", cents / 100.0)
    }
}
