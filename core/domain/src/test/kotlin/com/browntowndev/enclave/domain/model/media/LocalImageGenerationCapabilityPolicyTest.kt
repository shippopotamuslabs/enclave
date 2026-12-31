package com.browntowndev.enclave.domain.model.media

import com.browntowndev.enclave.domain.model.device.SnapdragonTier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

class LocalImageGenerationCapabilityPolicyTest {
    @Test
    fun `CAP-005 Gen2 QNN supports SD15 and blocks SDXL with exact reason`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(SnapdragonTier.GEN2, LocalImageGenTriState.YES),
            )

        assertEquals(LocalImageGenTriState.YES, capabilities.sd15NpuSupported)
        assertEquals(LocalImageGenTriState.NO, capabilities.sdxlNpuSupported)
        assertEquals("Requires Snapdragon 8 Gen 3+ with QNN.", capabilities.disabledReasonsByModelId[LocalImageGenerationModelId.SDXL_QNN])
    }

    @Test
    fun `CAP-006 Gen3 QNN supports SD15 SDXL and Juggernaut`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(SnapdragonTier.GEN3_PLUS, LocalImageGenTriState.YES),
            )

        assertEquals(LocalImageGenTriState.YES, capabilities.sd15NpuSupported)
        assertEquals(LocalImageGenTriState.YES, capabilities.sdxlNpuSupported)
        assertEquals(LocalImageGenTriState.YES, capabilities.juggernautXlNpuSupported)
    }

    @Test
    fun `CAP-009 Gen2 QNN blocks Juggernaut with exact reason`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(SnapdragonTier.GEN2, LocalImageGenTriState.YES),
            )

        assertEquals(LocalImageGenTriState.NO, capabilities.juggernautXlNpuSupported)
        assertEquals(
            "Requires Snapdragon 8 Gen 3+ with QNN.",
            capabilities.disabledReasonsByModelId[LocalImageGenerationModelId.JUGGERNAUT_XL_QNN],
        )
    }

    @Test
    fun `CAP-007 QNN probe failure blocks all local image pack downloads`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(SnapdragonTier.GEN3_PLUS, LocalImageGenTriState.NO),
            )

        assertFalse(capabilities.isAnyBackendUsable)
        // ENC-791 characterization divergence: the live port maps an NO NPU to
        // UNKNOWN SD1.5 NPU support (its else-branch), where the former policy
        // returned NO. The unified policy pins the port's shipping behavior;
        // no backend is usable either way.
        assertEquals(LocalImageGenTriState.UNKNOWN, capabilities.sd15NpuSupported)
        assertEquals(LocalImageGenTriState.NO, capabilities.sdxlNpuSupported)
    }

    // Characterization pins for the unified resolve (ENC-791): each mirrors a
    // port-level pin in LocalImageGenerationDevicePolicyTest.

    @Test
    @Tag("characterization")
    fun `characterization NO NPU with MNN probe recommends the CPU fallback`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(
                    SnapdragonTier.GEN2,
                    LocalImageGenTriState.NO,
                    mnnProbeResult = 2,
                ),
            )

        assertEquals(LocalImageGenTriState.UNKNOWN, capabilities.sd15NpuSupported)
        assertEquals(LocalImageGenTriState.YES, capabilities.sd15CpuSupported)
        assertEquals(LocalImageGenerationBackendKind.CPU_MNN, capabilities.recommendedBackend)
        assertEquals(LocalImageGenerationModelId.SD15_CPU, capabilities.recommendedModelId)
        assertTrue(capabilities.disabledReasonsByModelId.isEmpty())
    }

    @Test
    @Tag("characterization")
    fun `characterization UNKNOWN NPU on Gen3Plus yields UNKNOWN SDXL and no recommendation without MNN`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(
                    SnapdragonTier.GEN3_PLUS,
                    LocalImageGenTriState.UNKNOWN,
                    mnnProbeResult = 0,
                ),
            )

        assertEquals(LocalImageGenTriState.UNKNOWN, capabilities.sd15NpuSupported)
        assertEquals(LocalImageGenTriState.UNKNOWN, capabilities.sdxlNpuSupported)
        assertEquals(LocalImageGenTriState.UNKNOWN, capabilities.juggernautXlNpuSupported)
        assertEquals(LocalImageGenerationBackendKind.NONE, capabilities.recommendedBackend)
        assertEquals(null, capabilities.recommendedModelId)
    }

    @Test
    @Tag("characterization")
    fun `characterization insufficient RAM preserves probed NPU and blocks the CPU fallback`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(
                    SnapdragonTier.GEN3_PLUS,
                    LocalImageGenTriState.YES,
                    totalMemoryBytes = 4L * 1024 * 1024 * 1024,
                    mnnProbeResult = 2,
                ),
            )

        assertEquals(LocalImageGenTriState.YES, capabilities.npuAvailable)
        assertEquals(LocalImageGenTriState.NO, capabilities.sd15NpuSupported)
        assertEquals(LocalImageGenTriState.NO, capabilities.sd15CpuSupported)
        assertEquals(LocalImageGenerationBackendKind.NONE, capabilities.recommendedBackend)
    }

    @Test
    @Tag("characterization")
    fun `characterization Gen1 emits the exact Hexagon diagnostic through the sink`() {
        val sunk = mutableListOf<String>()
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(
                    SnapdragonTier.GEN1,
                    LocalImageGenTriState.YES,
                    mnnProbeResult = 0,
                    diagnosticsSink = { sunk += it },
                ),
            )

        val expected =
            "SD1.5 QNN pack requires Hexagon V73 (Snapdragon 8 Gen 2+); " +
                "tier GEN1 cannot run it. Falling back to CPU."
        assertEquals(listOf(expected), sunk)
        assertEquals(listOf(expected), capabilities.diagnostics)
        assertEquals(LocalImageGenerationBackendKind.NONE, capabilities.recommendedBackend)
    }

    @Test
    @Tag("characterization")
    fun `characterization UNKNOWN tier with MNN probe keeps the CPU fallback`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(
                    SnapdragonTier.UNKNOWN,
                    LocalImageGenTriState.NO,
                    mnnProbeResult = 1,
                ),
            )

        assertEquals(LocalImageGenTriState.NO, capabilities.sd15NpuSupported)
        assertEquals(LocalImageGenTriState.YES, capabilities.sd15CpuSupported)
        assertEquals(LocalImageGenerationBackendKind.CPU_MNN, capabilities.recommendedBackend)
        assertEquals(LocalImageGenerationModelId.SD15_CPU, capabilities.recommendedModelId)
    }

    @Test
    fun `CAP-014 Gen1 QNN blocks SD15 NPU because graphs need Hexagon V73`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(SnapdragonTier.GEN1, LocalImageGenTriState.YES),
            )

        assertEquals(LocalImageGenTriState.NO, capabilities.sd15NpuSupported)
        assertEquals(LocalImageGenTriState.NO, capabilities.sdxlNpuSupported)
        assertEquals(LocalImageGenerationBackendKind.NONE, capabilities.recommendedBackend)
    }

    // CAP-008 ("When LocalImageGenerationCapabilityPortImpl.getCapabilities() runs") is asserted once
    // in core/infrastructure/inference/.../LocalImageGenerationDevicePolicyTest.kt per its test_spec "When" clause.

    @Test
    fun `MUT-002 QNN only SDXL-family gate fails because Gen2 QNN blocks SDXL and Juggernaut`() {
        val capabilities =
            LocalImageGenerationCapabilityPolicy.resolve(
                LocalImageGenerationCapabilityPolicy.ResolveInput(SnapdragonTier.GEN2, LocalImageGenTriState.YES),
            )

        assertEquals("Requires Snapdragon 8 Gen 3+ with QNN.", capabilities.disabledReasonsByModelId[LocalImageGenerationModelId.SDXL_QNN])
        assertEquals(
            "Requires Snapdragon 8 Gen 3+ with QNN.",
            capabilities.disabledReasonsByModelId[LocalImageGenerationModelId.JUGGERNAUT_XL_QNN],
        )
    }
}
