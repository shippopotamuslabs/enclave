package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UtilityOnnxRuntimeRequirementsTest {
    @Test
    fun requiredHeadroom_includesChatModelReserveWhenLoaded() {
        val loaded = UtilityOnnxRuntimeRequirements.requiredHeadroomBytes(chatModelLoaded = true)
        val idle = UtilityOnnxRuntimeRequirements.requiredHeadroomBytes(chatModelLoaded = false)
        assertEquals(
            UtilityOnnxRuntimeRequirements.LFM2_SESSION_BYTES +
                UtilityOnnxRuntimeRequirements.IN_FLIGHT_CHAT_MODEL_BYTES,
            loaded,
        )
        assertEquals(UtilityOnnxRuntimeRequirements.LFM2_SESSION_BYTES, idle)
    }

    @Test
    fun isSupportedAbi_trueWhenArm64First() {
        assertTrue(UtilityOnnxRuntimeRequirements.isSupportedAbi(listOf("arm64-v8a")))
        assertTrue(UtilityOnnxRuntimeRequirements.isSupportedAbi(listOf("arm64-v8a", "x86_64")))
    }

    @Test
    fun isSupportedAbi_falseWhenX86FirstEvenWithArm64Secondary() {
        assertFalse(UtilityOnnxRuntimeRequirements.isSupportedAbi(listOf("x86_64", "arm64-v8a")))
        assertFalse(UtilityOnnxRuntimeRequirements.isSupportedAbi(listOf("x86_64")))
    }

    @Test
    fun isSupportedAbi_falseWhenEmpty() {
        assertFalse(UtilityOnnxRuntimeRequirements.isSupportedAbi(emptyList()))
    }
}
