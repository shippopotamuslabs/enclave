package com.browntowndev.enclave.presentation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PaywallPricingTest {
    @Test
    fun `default placeholders format to the mockup prices`() {
        val pricing = PaywallPricing.DEFAULT
        assertEquals("$12.99", pricing.monthlyPriceLabel())
        assertEquals("$79.99", pricing.yearlyPriceLabel())
        assertEquals("$6.67", pricing.yearlyMonthlyPriceLabel())
    }

    @Test
    fun `save percent is computed from the two amounts`() {
        // (12 * 1299 - 7999) / (12 * 1299) = 48.68% -> 49%.
        assertEquals(49, PaywallPricing.DEFAULT.savePercent)
        assertEquals("Save 49%", PaywallPricing.DEFAULT.saveChipLabel())
        assertEquals(50, PaywallPricing(monthlyCents = 1000, yearlyCents = 6000).savePercent)
    }

    @Test
    fun `default monthly amount stays pinned to the rollout Stripe price`() {
        // ENC-1375 C7: monthlyCents MUST equal the live STRIPE_PRICE_ID
        // amount at rollout; this pin catches accidental drift here.
        // (Equality with Stripe itself is Sean's rollout check.)
        assertEquals(1299, PaywallPricing.DEFAULT.monthlyCents)
    }

    @Test
    fun `yearly is unavailable until a yearly Stripe price exists`() {
        assertEquals(false, PaywallPricing.DEFAULT.isYearlyAvailable)
    }

    @Test
    fun `effective yearly monthly price rounds to the nearest cent`() {
        assertEquals(667, PaywallPricing.DEFAULT.yearlyMonthlyCents)
        assertEquals("$10.00", PaywallPricing.formatCents(1000))
    }
}
