package com.browntowndev.enclave.core.infrastructure.inference.media.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.inference.ShadowFakeNativeLocalImageGenRuntime
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationMemoryPolicy
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.localimagegen.LocalImageGenConstants
import com.browntowndev.enclave.localimagegen.NativeLocalImageGenRuntime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File

/**
 * Pins the current, pre-dedup behavior of both Stable Diffusion backends
 * (ENC-792 slice 3). The shared generate path is identical; the preflight
 * checks diverge and are pinned per backend below.
 */
@ExtendWith(RobolectricExtension::class)
@Config(shadows = [ShadowFakeNativeLocalImageGenRuntime::class])
@Tag("slow")
class StableDiffusionBackendCharacterizationTest {
    @TempDir
    lateinit var tempDir: File

    private lateinit var nativeRuntime: NativeLocalImageGenRuntime

    @BeforeEach
    fun setUp() {
        // The shadow's @Resetter does not reliably clear its companion state
        // between classes in this suite, so reset it explicitly.
        ShadowFakeNativeLocalImageGenRuntime.reset()
        val context: Context = ApplicationProvider.getApplicationContext()
        nativeRuntime = NativeLocalImageGenRuntime(context)
    }

    @Test
    @Tag("characterization")
    fun `QNN probe one is below its threshold of two and reports not packaged`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.QNN_NPU] = 1

            val result = QnnStableDiffusionBackend(nativeRuntime).generate(qnnRequest())

            val error = result.exceptionOrNull()
            assertTrue(error is LocalImageGenerationError.RuntimeNotPackaged, "got $error")
            assertEquals(
                "QNN_NPU runtime not available: QNN probe=1. Package libQnnHtp.so and model under ${tempDir.absolutePath}.",
                error?.message,
            )
            assertTrue(ShadowFakeNativeLocalImageGenRuntime.generateCalls.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `QNN ensures runtime for the model before probing`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.QNN_NPU] = 2
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = { params ->
                File(params.outputPath).writeBytes(byteArrayOf(1))
                LocalImageGenConstants.RESULT_OK
            }

            val result = QnnStableDiffusionBackend(nativeRuntime).generate(qnnRequest())

            assertTrue(result.isSuccess, "got $result")
            assertEquals(
                listOf(LocalImageGenerationModelId.JUGGERNAUT_XL_QNN),
                ShadowFakeNativeLocalImageGenRuntime.ensuredModels,
            )
        }

    @Test
    @Tag("characterization")
    fun `QNN missing skel runtime reports not packaged naming the skel library`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.QNN_NPU] = 2
            ShadowFakeNativeLocalImageGenRuntime.qnnRuntimeReady = false

            val result = QnnStableDiffusionBackend(nativeRuntime).generate(qnnRequest())

            val error = result.exceptionOrNull()
            assertTrue(error is LocalImageGenerationError.RuntimeNotPackaged, "got $error")
            assertEquals(
                "QNN_NPU runtime not available: Missing QNN runtime libQnnHtpV79Skel.so for " +
                    "JUGGERNAUT_XL_QNN. Re-sync QNN assets (scripts/sync-qnn-jniLibs.sh) and reinstall the app.",
                error?.message,
            )
            assertTrue(ShadowFakeNativeLocalImageGenRuntime.generateCalls.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `MNN never ensures the QNN runtime`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.CPU_MNN] = 1
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = { params ->
                File(params.outputPath).writeBytes(byteArrayOf(1))
                LocalImageGenConstants.RESULT_OK
            }

            val result = MnnCpuStableDiffusionBackend(nativeRuntime).generate(mnnRequest())

            assertTrue(result.isSuccess, "got $result")
            assertTrue(ShadowFakeNativeLocalImageGenRuntime.ensuredModels.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `MNN missing output file fails with its own message`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.CPU_MNN] = 1
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = { LocalImageGenConstants.RESULT_OK }

            val result = MnnCpuStableDiffusionBackend(nativeRuntime).generate(mnnRequest())

            val error = result.exceptionOrNull()
            assertTrue(error is LocalImageGenerationError.GenerationFailed, "got $error")
            assertEquals(
                "Local image generation failed on CPU_MNN: Output file missing after MNN run.",
                error?.message,
            )
        }

    @Test
    @Tag("characterization")
    fun `QNN missing output file fails with its own message`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.QNN_NPU] = 2
            ShadowFakeNativeLocalImageGenRuntime.qnnRuntimeReady = true
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = { LocalImageGenConstants.RESULT_OK }

            val result = QnnStableDiffusionBackend(nativeRuntime).generate(qnnRequest())

            val error = result.exceptionOrNull()
            assertTrue(error is LocalImageGenerationError.GenerationFailed, "got $error")
            assertEquals(
                "Local image generation failed on QNN_NPU: Output file missing after QNN run.",
                error?.message,
            )
        }

    @Test
    @Tag("characterization")
    fun `both backends map the request to identical native params except backend kind`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.CPU_MNN] = 1
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.QNN_NPU] = 2
            ShadowFakeNativeLocalImageGenRuntime.qnnRuntimeReady = true
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = { params ->
                File(params.outputPath).writeBytes(byteArrayOf(1))
                LocalImageGenConstants.RESULT_OK
            }

            assertTrue(MnnCpuStableDiffusionBackend(nativeRuntime).generate(mnnRequest()).isSuccess)
            assertTrue(QnnStableDiffusionBackend(nativeRuntime).generate(qnnRequest()).isSuccess)

            val (mnnParams, qnnParams) = ShadowFakeNativeLocalImageGenRuntime.generateCalls
            assertEquals(LocalImageGenerationBackendKind.CPU_MNN, mnnParams.backend)
            assertEquals(LocalImageGenerationBackendKind.QNN_NPU, qnnParams.backend)
            for (params in listOf(mnnParams, qnnParams)) {
                assertEquals(tempDir.absolutePath, params.modelDir)
                assertEquals("a castle", params.prompt)
                assertEquals("blurry", params.negativePrompt)
                assertEquals(768, params.width)
                assertEquals(512, params.height)
                assertEquals(30, params.steps)
                assertEquals(6.5f, params.cfgScale)
                assertEquals("euler", params.scheduler)
                assertEquals(7L, params.seed)
                assertEquals(File(tempDir, "output.png").absolutePath, params.outputPath)
                assertEquals(LocalImageGenConstants.MODE_IMG2IMG, params.mode)
                assertEquals(0.6f, params.denoiseStrength)
                assertEquals("/tmp/init.png", params.initImagePath)
                assertEquals(LocalImageGenConstants.MEMORY_POLICY_FULL, params.memoryPolicy)
            }
        }

    @Test
    @Tag("characterization")
    fun `both backends delegate cancel to the native runtime`() {
        MnnCpuStableDiffusionBackend(nativeRuntime).cancel()
        QnnStableDiffusionBackend(nativeRuntime).cancel()

        assertEquals(2, ShadowFakeNativeLocalImageGenRuntime.cancelCount)
    }

    private fun mnnRequest(): LocalImageGenerationNativeRequest = sharedRequest(LocalImageGenerationBackendKind.CPU_MNN, LocalImageGenerationModelId.SD15_CPU)

    private fun qnnRequest(): LocalImageGenerationNativeRequest =
        sharedRequest(LocalImageGenerationBackendKind.QNN_NPU, LocalImageGenerationModelId.JUGGERNAUT_XL_QNN)

    private fun sharedRequest(
        backend: LocalImageGenerationBackendKind,
        modelId: LocalImageGenerationModelId,
    ): LocalImageGenerationNativeRequest =
        LocalImageGenerationNativeRequest(
            backend = backend,
            modelId = modelId,
            modelDir = tempDir.absolutePath,
            prompt = "a castle",
            negativePrompt = "blurry",
            width = 768,
            height = 512,
            steps = 30,
            cfgScale = 6.5f,
            scheduler = "euler",
            seed = 7L,
            outputPathPrefix = File(tempDir, "output").absolutePath,
            mode = LocalImageGenerationMode.IMG2IMG,
            initImagePath = "/tmp/init.png",
            denoiseStrength = 0.6f,
            memoryPolicy = LocalImageGenerationMemoryPolicy.FULL,
        )
}
