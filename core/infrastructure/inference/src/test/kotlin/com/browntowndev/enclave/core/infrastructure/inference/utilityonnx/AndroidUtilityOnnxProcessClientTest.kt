package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
class AndroidUtilityOnnxProcessClientTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val sampleRequest =
        UtilityOnnxGenerationRequest(
            graphPath = "model.onnx",
            tokenizerPath = "tokenizer.json",
            configJson = "{}",
            userMessage = "How to bake bread?",
            timeoutMs = 37_500L,
        )

    @Test
    fun `execute returns TransportFailed without binding on unsupported ABI`() =
        runTest {
            val client =
                AndroidUtilityOnnxProcessClient(
                    context = context,
                    supportedAbisProvider = { listOf("x86_64") },
                )

            val result = client.execute(sampleRequest)

            assertTrue(result is UtilityOnnxRemoteResult.TransportFailed)
            assertTrue((result as UtilityOnnxRemoteResult.TransportFailed).reason.contains("unsupported"))
        }
}
