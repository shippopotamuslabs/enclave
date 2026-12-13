package com.browntowndev.enclave.domain.model.device

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SnapdragonSocClassifierTest {
    @Test
    fun `CAP-001 SM8450 classifies as GEN1`() {
        assertEquals(SnapdragonTier.GEN1, SnapdragonSocClassifier.tier("qcom sm8450"))
    }

    @Test
    fun `CAP-005 SM8350 classifies as GEN1`() {
        assertEquals(SnapdragonTier.GEN1, SnapdragonSocClassifier.tier("qcom sm8350"))
    }

    @Test
    fun `CAP-006 lahaina classifies as GEN1`() {
        assertEquals(SnapdragonTier.GEN1, SnapdragonSocClassifier.tier("qcom lahaina"))
    }

    @Test
    fun `CAP-002 SM8550 kalama classifies as GEN2`() {
        assertEquals(SnapdragonTier.GEN2, SnapdragonSocClassifier.tier("qcom sm8550 kalama"))
    }

    @Test
    fun `CAP-003 SM8750 pineapple classifies as GEN3_PLUS`() {
        assertEquals(SnapdragonTier.GEN3_PLUS, SnapdragonSocClassifier.tier("motorola sm8750 pineapple"))
    }

    @Test
    fun `CAP-007 canoe board classifies as GEN3_PLUS`() {
        // Motorola Razr Fold 2026 (SM8845): Build.BOARD is the canoe platform codename,
        // which must match even when SOC_MODEL does not carry the SM number.
        assertEquals(SnapdragonTier.GEN3_PLUS, SnapdragonSocClassifier.tier("qcom canoe"))
    }

    @Test
    fun `CAP-008 SM8850 classifies as GEN3_PLUS`() {
        assertEquals(SnapdragonTier.GEN3_PLUS, SnapdragonSocClassifier.tier("qcom sm8850"))
    }

    @Test
    fun `CAP-004 blank hardware classifies as UNKNOWN`() {
        assertEquals(SnapdragonTier.UNKNOWN, SnapdragonSocClassifier.tier(""))
    }
}
