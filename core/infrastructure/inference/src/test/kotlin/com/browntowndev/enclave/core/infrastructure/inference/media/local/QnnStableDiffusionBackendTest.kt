package com.browntowndev.enclave.core.infrastructure.inference.media.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.core.infrastructure.inference.ShadowFakeNativeLocalImageGenRuntime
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

@ExtendWith(RobolectricExtension::class)
@Config(shadows = [ShadowFakeNativeLocalImageGenRuntime::class])
@Tag("slow")
class QnnStableDiffusionBackendTest {
    @TempDir
    lateinit var tempDir: File

    private lateinit var nativeRuntime: NativeLocalImageGenRuntime

    @BeforeEach
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        nativeRuntime = NativeLocalImageGenRuntime(context)
        ShadowFakeNativeLocalImageGenRuntime.probeResults[LocalImageGenerationBackendKind.QNN_NPU] = 2
        ShadowFakeNativeLocalImageGenRuntime.qnnRuntimeReady = true
    }

    @Test
    fun `QNN generation succeeds when native returns ok`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = { params ->
                File(params.outputPath).writeBytes(byteArrayOf(1))
                LocalImageGenConstants.RESULT_OK
            }
            val backend = QnnStableDiffusionBackend(nativeRuntime, FakeLoggingPort())

            val result = backend.generate(request())

            assertTrue(result.isSuccess)
            assertTrue(File(result.getOrThrow().outputPaths.single()).isFile)
        }

    @Test
    fun `QNN native init failure surfaces EngineUnavailable with correlation id and one exceptional record`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = null
            ShadowFakeNativeLocalImageGenRuntime.generateResult = LocalImageGenConstants.RESULT_INIT_FAILED
            ShadowFakeNativeLocalImageGenRuntime.lastError = "Failed to create tokenizer from tokenizer.json."
            val loggingPort = FakeLoggingPort()

            val result = QnnStableDiffusionBackend(nativeRuntime, loggingPort).generate(request())

            val error = result.exceptionOrNull()
            assertTrue(error is LocalImageGenerationError.EngineUnavailable, "expected EngineUnavailable, got $error")
            error as LocalImageGenerationError.EngineUnavailable
            assertEquals(LocalImageGenerationBackendKind.QNN_NPU, error.backend)
            assertEquals(LocalImageGenerationModelId.JUGGERNAUT_XL_QNN, error.modelId)
            assertEquals("Failed to create tokenizer from tokenizer.json.", error.detail)
            assertTrue(
                error.correlationId.matches(Regex("^[A-Z0-9]{4}-[A-Z0-9]{4}$")),
                "correlation id not in XXXX-XXXX form: ${error.correlationId}",
            )
            assertEquals(
                "There's a problem with the app, so it can't use this model right now. (Ref: ${error.correlationId})",
                error.message,
            )
            assertEquals(1, loggingPort.exceptionalCalls.size)
            val record = loggingPort.exceptionalCalls.single()
            assertTrue(record.throwable === error)
            assertTrue(record.message.contains(error.correlationId), "record missing correlation id: ${record.message}")
            assertTrue(record.message.contains(error.detail), "record missing native detail: ${record.message}")
        }

    @Test
    fun `QNN native mid-generation failure stays GenerationFailed with no exceptional record`() =
        runTest {
            ShadowFakeNativeLocalImageGenRuntime.generateHandler = null
            ShadowFakeNativeLocalImageGenRuntime.generateResult = LocalImageGenConstants.RESULT_FAILED
            ShadowFakeNativeLocalImageGenRuntime.lastError = "QNN graph execution failed."
            val loggingPort = FakeLoggingPort()

            val result = QnnStableDiffusionBackend(nativeRuntime, loggingPort).generate(request())

            assertTrue(result.exceptionOrNull() is LocalImageGenerationError.GenerationFailed)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    private fun request(): LocalImageGenerationNativeRequest =
        LocalImageGenerationNativeRequest(
            backend = LocalImageGenerationBackendKind.QNN_NPU,
            modelId = LocalImageGenerationModelId.JUGGERNAUT_XL_QNN,
            modelDir = tempDir.absolutePath,
            prompt = "a giraffe",
            negativePrompt = "nude, naked, nsfw, explicit",
            width = 1024,
            height = 1024,
            steps = 24,
            cfgScale = 4.0f,
            scheduler = "dpm",
            seed = 42L,
            outputPathPrefix = File(tempDir, "output").absolutePath,
        )
}
