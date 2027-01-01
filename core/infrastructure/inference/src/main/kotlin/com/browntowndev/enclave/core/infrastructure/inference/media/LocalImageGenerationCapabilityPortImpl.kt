package com.browntowndev.enclave.core.infrastructure.inference.media

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.core.infrastructure.inference.media.local.SnapdragonDeviceClassifier
import com.browntowndev.enclave.domain.model.device.SnapdragonTier
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilityPolicy
import com.browntowndev.enclave.localimagegen.NativeLocalImageGenRuntime
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalImageGenerationCapabilityPortImpl
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val nativeRuntime: NativeLocalImageGenRuntime,
    ) : LocalImageGenerationCapabilityPort {
        override fun getCapabilities(): LocalImageGenerationCapabilities {
            val diagnostics = mutableListOf<String>()
            val arm64 = "arm64-v8a" in Build.SUPPORTED_ABIS.toSet()
            if (!arm64) {
                diagnostics += "Requires arm64-v8a ABI."
            }

            val totalMem = readTotalMemoryBytes()
            if (totalMem < LocalImageGenerationCapabilityPolicy.MIN_RAM_BYTES) {
                diagnostics += "Insufficient RAM for local diffusion (need >= 8 GiB)."
            }

            val tier = SnapdragonDeviceClassifier.tier()
            diagnostics += "Snapdragon tier: $tier."

            val qnnProbe = probeBackend(LocalImageGenerationBackendKind.QNN_NPU, diagnostics, "QNN")
            val mnnProbe = probeBackend(LocalImageGenerationBackendKind.CPU_MNN, diagnostics, "MNN")

            val npuAvailable = resolveNpuAvailable(tier != SnapdragonTier.UNKNOWN, qnnProbe, diagnostics)

            // All gating logic lives in LocalImageGenerationCapabilityPolicy; this
            // port only probes hardware and forwards the raw results. The policy
            // emits its own diagnostics (Hexagon fallback) into the same list via
            // the sink, preserving the historical diagnostic order.
            return LocalImageGenerationCapabilityPolicy
                .resolve(
                    LocalImageGenerationCapabilityPolicy.ResolveInput(
                        snapdragonTier = tier,
                        npuAvailable = npuAvailable,
                        totalMemoryBytes = totalMem,
                        isArm64 = arm64,
                        mnnProbeResult = mnnProbe,
                        diagnosticsSink = { diagnostics += it },
                    ),
                ).copy(diagnostics = diagnostics)
        }

        private fun readTotalMemoryBytes(): Long {
            val activityManager = context.getSystemService(ActivityManager::class.java) ?: return 0L
            val memoryInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memoryInfo)
            return memoryInfo.totalMem
        }

        private fun probeBackend(
            backend: LocalImageGenerationBackendKind,
            diagnostics: MutableList<String>,
            label: String,
        ): Int =
            runCatching { nativeRuntime.probe(backend) }
                .getOrElse {
                    diagnostics += "$label probe failed: ${it.message}"
                    0
                }

        private fun resolveNpuAvailable(
            snapdragon: Boolean,
            qnnProbe: Int,
            diagnostics: MutableList<String>,
        ): LocalImageGenTriState =
            when {
                !snapdragon -> LocalImageGenTriState.NO
                qnnProbe >= 2 -> LocalImageGenTriState.YES
                qnnProbe == 1 -> LocalImageGenTriState.UNKNOWN
                else -> {
                    diagnostics += "QNN libraries not packaged (probe=0)."
                    LocalImageGenTriState.NO
                }
            }
    }
