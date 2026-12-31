@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.google.android.gms.tasks.Tasks
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
class ShareMediaMimeWireTest {
    @Test
    fun `webp uri uses image webp wire mime`() =
        runTest {
            assertEquals("image/webp", deriveShareMediaMime("file://picture.webp"))
            assertEquals("image/webp", wireMimeFor("file://picture.webp"))
        }

    @Test
    fun `unknown extension falls back to jpeg wire mime`() =
        runTest {
            assertEquals("image/jpeg", deriveShareMediaMime("file://picture.unknownext99"))
            assertEquals("image/jpeg", wireMimeFor("file://picture.unknownext99"))
        }

    private suspend fun wireMimeFor(uri: String): String {
        val functions = mockk<FirebaseFunctions>(relaxed = true)
        val studioRepository = FakeStudioPort()
        studioRepository.mediaBytes[uri] = byteArrayOf(1, 2, 3)
        val callable = mockk<HttpsCallableReference>(relaxed = true)
        val result = mockk<HttpsCallableResult>(relaxed = true)
        every { result.getData() } returns
            mapOf("shareId" to "share123", "shareUrl" to "https://enclave-app.com/share/share123")
        every { functions.getHttpsCallable("createShareSnapshot") } returns callable
        val requestSlot = slot<Map<String, Any>>()
        every { callable.call(capture(requestSlot)) } returns Tasks.forResult(result)
        val repository =
            FirestoreShareRepository(
                functions = functions,
                studioRepository = studioRepository,
                tokenPort = ProvidedInferenceTokenPort { "test-token" },
                endpointsPort = ProvidedEndpointsPort { name -> "https://example.test/$name" },
                okHttpClient = OkHttpClient(),
            )
        val message =
            Message(
                id = MessageId("msg1"),
                chatId = ChatId("chat1"),
                content = Content(text = "Hello", imageUris = listOf(uri)),
                role = Role.USER,
                createdAt = 1000L,
            )
        repository.shareChat(listOf(message))
        val wireEntry = (requestSlot.captured["media"] as List<*>).single() as Map<*, *>
        return wireEntry["mime"] as String
    }
}
