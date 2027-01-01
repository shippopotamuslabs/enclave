package com.browntowndev.enclave.core.infrastructure.inference.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.localimagegen.NativeImageGenGenerateParams
import com.browntowndev.enclave.localimagegen.NativeLocalImageGenRuntime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Host JVMs have no `liblocal_image_gen_jni.so` (arm64-only build), so the
 * real runtime must construct without throwing and report degraded values
 * instead of dying in `LocalImageGenNative.<clinit>` (emulator startup crash).
 */
@ExtendWith(RobolectricExtension::class)
class NativeLocalImageGenRuntimeUnavailableTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @BeforeEach
    fun setUp() {
        // Robolectric leaves nativeLibraryDir null; QnnRuntimeDirResolver
        // dereferences it during construction (unrelated to the native-lib
        // guard under test). Point it at a temp dir with no QNN libs.
        context.applicationInfo.nativeLibraryDir =
            java.io.File(context.cacheDir, "no-native-libs").absolutePath
    }

    @Test
    fun `construction succeeds and probes report not packaged when native lib is absent`() {
        val runtime = NativeLocalImageGenRuntime(context)

        assertEquals(0, runtime.probe(LocalImageGenerationBackendKind.QNN_NPU))
        assertEquals(0, runtime.probe(LocalImageGenerationBackendKind.CPU_MNN))
    }

    @Test
    fun `generate fails cleanly and progress is null when native lib is absent`() {
        val runtime = NativeLocalImageGenRuntime(context)
        val params =
            NativeImageGenGenerateParams(
                backend = LocalImageGenerationBackendKind.CPU_MNN,
                modelDir = "/nonexistent/model",
                prompt = "a cat",
                negativePrompt = null,
                width = 512,
                height = 512,
                steps = 20,
                cfgScale = 7.0f,
                scheduler = "euler",
                seed = 1L,
                outputPath = "/nonexistent/out.png",
                mode = 0,
                denoiseStrength = 1.0f,
                initImagePath = null,
                memoryPolicy = 0,
            )

        assertEquals(-1, runtime.generate(params))
        assertNull(runtime.currentGenerationProgress())
        assertNotNull(runtime.lastGenerationError())
        assertTrue(runtime.lastGenerationError()!!.contains("unavailable"))
        runtime.cancel()
    }
}
