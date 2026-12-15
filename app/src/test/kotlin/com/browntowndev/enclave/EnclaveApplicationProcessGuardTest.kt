package com.browntowndev.enclave

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EnclaveApplicationProcessGuardTest {
    @Test
    fun `identifies isolated utility onnx worker process`() {
        assertTrue(isIsolatedUtilityOnnxProcess("com.browntowndev.enclave:utility_onnx"))
        assertTrue(isIsolatedUtilityOnnxProcess(":utility_onnx"))
        assertFalse(isIsolatedUtilityOnnxProcess("com.browntowndev.enclave"))
        assertFalse(isIsolatedUtilityOnnxProcess(null))
    }
}
