package com.browntowndev.enclave.app

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * Guards ENC-870 release packaging invariants:
 * 1. R8 must keep `ai.onnxruntime.**` so `libonnxruntime4j_jni.so` FindClass/GetMethodID
 *    lookups in `OrtSession.getInputInfo` never see obfuscated names and abort.
 * 2. `UtilityOnnxProcessService` must run in the isolated `:utility_onnx` process.
 */
class OnnxProguardRulesTest {
    @Test
    fun `proguard rules keep ai onnxruntime classes and members`() {
        val proguardRules = projectRoot().resolve("app/proguard-rules.pro").readText()
        assertTrue(
            proguardRules.contains("-keep class ai.onnxruntime.** { *; }"),
            "app/proguard-rules.pro must keep ai.onnxruntime.** for JNI FindClass lookups (ENC-870)",
        )
    }

    @Test
    fun `manifest isolates UtilityOnnxProcessService in dedicated utility_onnx process`() {
        val manifest = projectRoot().resolve("app/src/main/AndroidManifest.xml").readText()
        assertTrue(
            manifest.contains("UtilityOnnxProcessService"),
            "AndroidManifest.xml must declare UtilityOnnxProcessService",
        )
        assertTrue(
            manifest.contains("""android:process=":utility_onnx""""),
            "UtilityOnnxProcessService must run in android:process=\":utility_onnx\"",
        )
    }

    private fun projectRoot(): Path {
        var current = Path.of(System.getProperty("user.dir"))
        while (current.parent != null && !Files.exists(current.resolve("settings.gradle.kts"))) {
            current = current.parent
        }
        return current
    }
}
