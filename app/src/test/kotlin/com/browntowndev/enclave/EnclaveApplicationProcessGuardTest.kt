package com.browntowndev.enclave

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxProcessService
import com.browntowndev.enclave.testing.projectRoot
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(application = Application::class)
class EnclaveApplicationProcessGuardTest {
    @Test
    fun `identifies isolated utility onnx worker process`() {
        assertTrue(
            isIsolatedUtilityOnnxProcess(
                "com.browntowndev.enclave${UtilityOnnxProcessService.PROCESS_SUFFIX}",
            ),
        )
        assertTrue(isIsolatedUtilityOnnxProcess(UtilityOnnxProcessService.PROCESS_SUFFIX))
        assertFalse(isIsolatedUtilityOnnxProcess("com.browntowndev.enclave"))
        assertFalse(isIsolatedUtilityOnnxProcess(null))
    }

    @Test
    fun `EnclaveApplication startup triggers provided roster refresh`() {
        val lines =
            projectRoot()
                .resolve("app/src/main/kotlin/com/browntowndev/enclave/EnclaveApplication.kt")
                .toFile()
                .readLines()

        fun liveLineIndex(predicate: (String) -> Boolean): Int =
            lines.indexOfFirst { line -> !line.trimStart().startsWith("//") && predicate(line) }

        val onCreateIndex = liveLineIndex { it.contains("override fun onCreate()") }
        val startIndex =
            liveLineIndex { it.contains("observeProvidedRosterUseCase().start(applicationScope)") }
        // Member declarations sit at 4-space indent; onCreate locals at 8+.
        val nextDeclIndex =
            lines.indices.firstOrNull { index ->
                index > onCreateIndex &&
                    Regex("^ {4}(override|internal|private|fun|val)\\b").containsMatchIn(lines[index])
            } ?: -1

        assertTrue(onCreateIndex >= 0, "EnclaveApplication.onCreate declaration not found")
        assertTrue(
            startIndex > onCreateIndex,
            "EnclaveApplication.onCreate must start the provided roster refresh (ENC-1042)",
        )
        assertTrue(
            nextDeclIndex > startIndex,
            "roster refresh start must live inside onCreate, before the next declaration (ENC-1042)",
        )
    }

    @Test
    fun `coil and workmanager entry points avoid main hilt graph in isolated utility onnx process`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val enclaveApp = EnclaveApplication()
        var imageLoaderProviderCalled = false
        var workerFactoryProviderCalled = false

        val isolatedLoader =
            enclaveApp.resolveImageLoader(
                context = context,
                processName = "com.browntowndev.enclave${UtilityOnnxProcessService.PROCESS_SUFFIX}",
                mainLoaderProvider = {
                    imageLoaderProviderCalled = true
                    error("Main imageLoader must not be resolved in :utility_onnx")
                },
            )
        val isolatedWorkConfig =
            enclaveApp.resolveWorkManagerConfiguration(
                processName = "com.browntowndev.enclave${UtilityOnnxProcessService.PROCESS_SUFFIX}",
                mainWorkerFactoryProvider = {
                    workerFactoryProviderCalled = true
                    error("Main workerFactory must not be resolved in :utility_onnx")
                },
            )

        assertNotNull(isolatedLoader)
        assertNotNull(isolatedWorkConfig)
        assertFalse(imageLoaderProviderCalled)
        assertFalse(workerFactoryProviderCalled)
    }
}
