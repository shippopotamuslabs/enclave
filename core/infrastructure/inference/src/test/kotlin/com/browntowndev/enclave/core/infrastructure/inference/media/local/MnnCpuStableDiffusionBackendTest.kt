package com.browntowndev.enclave.core.infrastructure.inference.media.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.core.infrastructure.inference.ShadowFakeNativeLocalImageGenRuntime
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

@ExtendWith(RobolectricExtension::class)
@Config(shadows = [ShadowFakeNativeLocalImageGenRuntime::class])
@Tag("slow")
class MnnCpuStableDiffusionBackendTest {
    @TempDir
    lateinit var tempDir: File

    private lateinit var nativeRuntime: NativeLocalImageGenRuntime

    @BeforeEach
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        nativeRuntime = NativeLocalImageGenRuntime(context)
    }

    @Test
    fun `MNN probe one is ready and generation succeeds`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.CPU_MNN] = 1
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = { params ->
                File(params.outputPath).writeBytes(byteArrayOf(1))
                0
            }
            val backend = MnnCpuStableDiffusionBackend(nativeRuntime)

            val result = backend.generate(request())

            assertTrue(result.isSuccess)
            assertTrue(File(result.getOrThrow().outputPaths.single()).isFile)
        }

    @Test
    fun `MNN probe zero reports runtime not packaged`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.CPU_MNN] = 0

            val result = MnnCpuStableDiffusionBackend(nativeRuntime).generate(request())

            assertTrue(result.exceptionOrNull() is LocalImageGenerationError.RuntimeNotPackaged)
        }

    @Test
    fun `MNN native init failure surfaces EngineUnavailable with correlation id`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.CPU_MNN] = 1
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = null
            ShadowFakeNativeLocalImageGenRuntime.generateResult =
                com.browntowndev.enclave.localimagegen.LocalImageGenConstants.RESULT_INIT_FAILED
            ShadowFakeNativeLocalImageGenRuntime.lastError = "Tokenizer support is not linked into this build."

            val result = MnnCpuStableDiffusionBackend(nativeRuntime).generate(request())

            val error = result.exceptionOrNull()
            assertTrue(error is LocalImageGenerationError.EngineUnavailable, "expected EngineUnavailable, got $error")
            error as LocalImageGenerationError.EngineUnavailable
            assertEquals(LocalImageGenerationBackendKind.CPU_MNN, error.backend)
            assertEquals(LocalImageGenerationModelId.SD15_CPU, error.modelId)
            assertEquals("Tokenizer support is not linked into this build.", error.detail)
            assertTrue(
                error.correlationId.matches(Regex("^[A-Z0-9]{4}-[A-Z0-9]{4}$")),
                "correlation id not in XXXX-XXXX form: ${error.correlationId}",
            )
            // User copy carries the same correlation id and no native detail.
            assertEquals(
                "There's a problem with the app, so it can't use this model right now. (Ref: ${error.correlationId})",
                error.message,
            )
        }

    @Test
    fun `MNN native mid-generation failure stays GenerationFailed`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.CPU_MNN] = 1
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = null
            ShadowFakeNativeLocalImageGenRuntime.generateResult =
                com.browntowndev.enclave.localimagegen.LocalImageGenConstants.RESULT_FAILED
            ShadowFakeNativeLocalImageGenRuntime.lastError = "UNet session failed at step 3."

            val result = MnnCpuStableDiffusionBackend(nativeRuntime).generate(request())

            assertTrue(result.exceptionOrNull() is LocalImageGenerationError.GenerationFailed)
        }

    private fun request(): LocalImageGenerationNativeRequest =
        LocalImageGenerationNativeRequest(
            backend = LocalImageGenerationBackendKind.CPU_MNN,
            modelId = LocalImageGenerationModelId.SD15_CPU,
            modelDir = tempDir.absolutePath,
            prompt = "test",
            negativePrompt = null,
            width = 512,
            height = 512,
            steps = 20,
            cfgScale = 7.5f,
            scheduler = "dpm",
            seed = 42L,
            outputPathPrefix = File(tempDir, "output").absolutePath,
        )
}
