package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.os.Binder
import android.os.Parcel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
class UtilityOnnxIpcContractTest {
    @Test
    fun `request parcel round-trips paths, config, prompt, and callback binder`() {
        val callback = Binder()
        val parcel = Parcel.obtain()
        try {
            UtilityOnnxIpcContract.writeGenerateRequest(
                data = parcel,
                graphPath = "/data/user/0/models/model_q4.onnx",
                tokenizerPath = "/data/user/0/models/tokenizer.json",
                configJson = """{"instruction":"Title: "}""",
                userMessage = "How do I bake sourdough?",
                callbackBinder = callback,
            )
            parcel.setDataPosition(0)

            val decoded = UtilityOnnxIpcContract.readGenerateRequest(parcel)
            assertNotNull(decoded)
            assertEquals("/data/user/0/models/model_q4.onnx", decoded?.graphPath)
            assertEquals("/data/user/0/models/tokenizer.json", decoded?.tokenizerPath)
            assertEquals("""{"instruction":"Title: "}""", decoded?.configJson)
            assertEquals("How do I bake sourdough?", decoded?.userMessage)
            assertSame(callback, decoded?.callbackBinder)
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun `reply parcel round-trips nullable text and warning`() {
        val parcel = Parcel.obtain()
        try {
            UtilityOnnxIpcContract.writeGenerateReply(
                data = parcel,
                text = null,
                warning = "OrtException: missing weights",
            )
            parcel.setDataPosition(0)

            val decoded = UtilityOnnxIpcContract.readGenerateReply(parcel)
            assertNull(decoded.text)
            assertEquals("OrtException: missing weights", decoded.warning)
        } finally {
            parcel.recycle()
        }
    }
}
