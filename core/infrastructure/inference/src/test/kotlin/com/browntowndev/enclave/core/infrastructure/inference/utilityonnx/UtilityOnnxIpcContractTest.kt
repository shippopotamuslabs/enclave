package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.os.Binder
import android.os.Parcel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@ExtendWith(RobolectricExtension::class)
class UtilityOnnxIpcContractTest {
    @Test
    fun `request parcel round-trips requestId, paths, config, prompt, timeout, and callback binder`() {
        val callback = Binder()
        val parcel = Parcel.obtain()
        try {
            val request =
                UtilityOnnxGenerationRequest(
                    graphPath = "/data/user/0/models/model_q4.onnx",
                    tokenizerPath = "/data/user/0/models/tokenizer.json",
                    configJson = """{"instruction":"Title: "}""",
                    userMessage = "How do I bake sourdough?",
                    timeoutMs = 264_000L,
                )
            UtilityOnnxIpcContract.writeGenerateRequest(
                data = parcel,
                requestId = 42L,
                request = request,
                callbackBinder = callback,
            )
            parcel.setDataPosition(0)

            val decoded = UtilityOnnxIpcContract.readGenerateRequest(parcel)
            assertNotNull(decoded)
            assertEquals(42L, decoded?.requestId)
            assertEquals(request, decoded?.request)
            assertSame(callback, decoded?.callbackBinder)
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun `cancel parcel round-trips requestId and terminateWorker flag`() {
        val parcel = Parcel.obtain()
        try {
            UtilityOnnxIpcContract.writeCancelRequest(
                data = parcel,
                requestId = 99L,
                terminateWorker = true,
            )
            parcel.setDataPosition(0)

            val decoded = UtilityOnnxIpcContract.readCancelRequest(parcel)
            assertEquals(99L, decoded.requestId)
            assertTrue(decoded.terminateWorker)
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

    @Test
    fun `service sets cooperative cancel flag and terminates worker when timeout cancel arrives for active request`() {
        val requestStarted = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        val requestFinished = CountDownLatch(1)
        val observedCancelled = AtomicBoolean(false)
        val terminated = AtomicBoolean(false)
        val testService =
            UtilityOnnxProcessService(
                executeBlock = { _, isCancelled ->
                    requestStarted.countDown()
                    allowFinish.await(2, TimeUnit.SECONDS)
                    observedCancelled.set(isCancelled())
                    requestFinished.countDown()
                    UtilityOnnxExecutionOutcome(text = "ignored", warning = null)
                },
                workerExecutor = Executors.newSingleThreadExecutor(),
                terminateProcess = { terminated.set(true) },
            )

        val binder = testService.onBind(null)
        val generateParcel = Parcel.obtain()
        val cancelParcel = Parcel.obtain()
        val replyReceived = AtomicBoolean(false)
        val callback =
            object : Binder() {
                override fun onTransact(
                    code: Int,
                    data: Parcel,
                    reply: Parcel?,
                    flags: Int,
                ): Boolean {
                    replyReceived.set(true)
                    return true
                }
            }
        try {
            UtilityOnnxIpcContract.writeGenerateRequest(
                data = generateParcel,
                requestId = 7L,
                request = UtilityOnnxGenerationRequest("m.onnx", "t.json", "{}", "hello", 30_000L),
                callbackBinder = callback,
            )
            generateParcel.setDataPosition(0)
            assertTrue(binder.transact(UtilityOnnxIpcContract.TRANSACTION_GENERATE, generateParcel, null, 0))
            assertTrue(requestStarted.await(2, TimeUnit.SECONDS))

            UtilityOnnxIpcContract.writeCancelRequest(
                data = cancelParcel,
                requestId = 7L,
                terminateWorker = true,
            )
            cancelParcel.setDataPosition(0)
            assertTrue(binder.transact(UtilityOnnxIpcContract.TRANSACTION_CANCEL, cancelParcel, null, 0))

            assertTrue(terminated.get(), "Timeout cancellation of active request must terminate worker process")
            allowFinish.countDown()
            assertTrue(requestFinished.await(2, TimeUnit.SECONDS))
            assertTrue(observedCancelled.get(), "Active request must observe cooperative cancellation")
            assertFalse(replyReceived.get(), "Cancelled request must not send a reply")
        } finally {
            allowFinish.countDown()
            generateParcel.recycle()
            cancelParcel.recycle()
            testService.onDestroy()
        }
    }
}
