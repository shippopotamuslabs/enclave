package com.browntowndev.enclave.domain.model.media

import com.browntowndev.enclave.domain.model.device.SnapdragonTier

object LocalImageGenerationCapabilityPolicy {
    const val MIN_RAM_BYTES = 8L * 1024 * 1024 * 1024
    const val SDXL_BLOCKED_REASON = "Requires Snapdragon 8 Gen 3+ with QNN."

    /**
     * Single source of the local image generation gating logic.
     *
     * The infrastructure port probes the hardware (ABI, RAM, Snapdragon tier,
     * QNN and MNN probe results) and delegates here; this function owns every
     * tri-state outcome, the CPU-fallback recommendation, and the SDXL-family
     * disabled reasons. The semantics are the port's historical live behavior,
     * pinned by characterization tests in both modules (ENC-791):
     *
     * - The ABI/RAM gates apply per field, not as a global block: a failed
     *   gate forces every support flag to NO but preserves [npuAvailable]
     *   exactly as probed.
     * - An NPU of NO maps SD1.5 NPU support to UNKNOWN (the QNN host libraries
     *   being absent says nothing definitive about the NPU path), while a
     *   GEN3_PLUS tier with an UNKNOWN NPU maps SDXL support to UNKNOWN.
     * - SD1.5 CPU support comes from the MNN probe ([mnnProbeResult] >= 1)
     *   and is recommended whenever the NPU path is not a definite YES.
     *
     * Diagnostics produced while resolving (currently the Hexagon V73
     * fallback notice) are delivered to [diagnosticsSink] in emission order
     * and also returned in the capabilities' diagnostics; callers that keep
     * their own diagnostics list (the port, for probe diagnostics) pass a
     * sink that appends to it.
     */
    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun resolve(
        snapdragonTier: SnapdragonTier,
        npuAvailable: LocalImageGenTriState,
        totalMemoryBytes: Long = Long.MAX_VALUE,
        isArm64: Boolean = true,
        mnnProbeResult: Int = 0,
        diagnosticsSink: (String) -> Unit = {},
    ): LocalImageGenerationCapabilities {
        val emittedDiagnostics = mutableListOf<String>()
        val emitDiagnostic: (String) -> Unit = { message ->
            emittedDiagnostics += message
            diagnosticsSink(message)
        }

        val hardwareBlocked = !isArm64 || totalMemoryBytes < MIN_RAM_BYTES

        val sd15Npu = resolveSd15Npu(hardwareBlocked, snapdragonTier, npuAvailable, emitDiagnostic)
        val sd15Cpu =
            when {
                hardwareBlocked -> LocalImageGenTriState.NO
                mnnProbeResult >= 1 -> LocalImageGenTriState.YES
                else -> LocalImageGenTriState.NO
            }
        val sdxlNpu = resolveSdxlNpu(hardwareBlocked, snapdragonTier, npuAvailable)
        // Juggernaut shares the SDXL-family QNN gate (Gen3+).
        val juggernautNpu = sdxlNpu

        val disabledReasons =
            buildMap {
                if (sdxlNpu == LocalImageGenTriState.NO &&
                    npuAvailable == LocalImageGenTriState.YES &&
                    snapdragonTier != SnapdragonTier.GEN3_PLUS
                ) {
                    put(LocalImageGenerationModelId.SDXL_QNN, SDXL_BLOCKED_REASON)
                    put(LocalImageGenerationModelId.JUGGERNAUT_XL_QNN, SDXL_BLOCKED_REASON)
                }
            }

        val (recommendedBackend, recommendedModelId) =
            when {
                sd15Npu == LocalImageGenTriState.YES ->
                    LocalImageGenerationBackendKind.QNN_NPU to LocalImageGenerationModelId.SD15_QNN
                sd15Cpu == LocalImageGenTriState.YES ->
                    LocalImageGenerationBackendKind.CPU_MNN to LocalImageGenerationModelId.SD15_CPU
                else -> LocalImageGenerationBackendKind.NONE to null
            }

        return LocalImageGenerationCapabilities(
            snapdragonTier = snapdragonTier,
            npuAvailable = npuAvailable,
            sd15NpuSupported = sd15Npu,
            sd15CpuSupported = sd15Cpu,
            sdxlNpuSupported = sdxlNpu,
            juggernautXlNpuSupported = juggernautNpu,
            recommendedBackend = recommendedBackend,
            recommendedModelId = recommendedModelId,
            diagnostics = emittedDiagnostics,
            disabledReasonsByModelId = disabledReasons,
        )
    }

    private fun resolveSd15Npu(
        hardwareBlocked: Boolean,
        snapdragonTier: SnapdragonTier,
        npuAvailable: LocalImageGenTriState,
        emitDiagnostic: (String) -> Unit,
    ): LocalImageGenTriState =
        when {
            hardwareBlocked -> LocalImageGenTriState.NO
            snapdragonTier == SnapdragonTier.UNKNOWN -> LocalImageGenTriState.NO
            // The SD1.5 QNN pack ships Hexagon V73 graphs (8 Gen 2+). The QNN probe only
            // verifies host libraries, so older Hexagon DSPs (888/8 Gen 1) pass it and then
            // fail at graph load — they must fall back to the MNN CPU pipeline.
            snapdragonTier < SnapdragonTier.GEN2 -> {
                emitDiagnostic(
                    "SD1.5 QNN pack requires Hexagon V73 (Snapdragon 8 Gen 2+); " +
                        "tier $snapdragonTier cannot run it. Falling back to CPU.",
                )
                LocalImageGenTriState.NO
            }
            npuAvailable == LocalImageGenTriState.YES -> LocalImageGenTriState.YES
            npuAvailable == LocalImageGenTriState.UNKNOWN -> LocalImageGenTriState.UNKNOWN
            else -> LocalImageGenTriState.UNKNOWN
        }

    private fun resolveSdxlNpu(
        hardwareBlocked: Boolean,
        snapdragonTier: SnapdragonTier,
        npuAvailable: LocalImageGenTriState,
    ): LocalImageGenTriState =
        when {
            hardwareBlocked -> LocalImageGenTriState.NO
            snapdragonTier == SnapdragonTier.GEN3_PLUS && npuAvailable == LocalImageGenTriState.YES ->
                LocalImageGenTriState.YES
            snapdragonTier == SnapdragonTier.GEN3_PLUS && npuAvailable == LocalImageGenTriState.UNKNOWN ->
                LocalImageGenTriState.UNKNOWN
            else -> LocalImageGenTriState.NO
        }
}
