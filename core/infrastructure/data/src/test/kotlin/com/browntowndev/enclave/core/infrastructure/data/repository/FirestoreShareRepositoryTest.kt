@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Functions SDK surface, which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.domain.model.share.SharedFileAttachment
import com.browntowndev.enclave.domain.model.share.SharedMedia
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.share.SharedMessage
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Base64

private class FakeShareSnapshotFetcher(
    var result: ShareSnapshotFetch,
) : ShareSnapshotFetcher {
    val calls = mutableListOf<String>()

    override suspend fun fetch(shareId: String): ShareSnapshotFetch {
        calls += shareId
        return result
    }
}

class FirestoreShareRepositoryTest {
    private val functions = mockk<FirebaseFunctions>(relaxed = true)
    private val studioRepository = FakeStudioPort()
    private val fetcher = FakeShareSnapshotFetcher(ShareSnapshotFetch.NotFound)
    private var enrollRequest: Request? = null
    private var idToken: String? = "test-token"
    private var enrollResponseCode = 200
    private lateinit var repository: FirestoreShareRepository

    @BeforeEach
    fun setup() {
        enrollRequest = null
        idToken = "test-token"
        enrollResponseCode = 200
        fetcher.result = ShareSnapshotFetch.NotFound
        fetcher.calls.clear()
        val okHttpClient =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    enrollRequest = chain.request()
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(enrollResponseCode)
                        .message(if (enrollResponseCode == 200) "OK" else "Error")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                }.build()
        repository =
            FirestoreShareRepository(
                functions = functions,
                studioRepository = studioRepository,
                tokenPort = ProvidedInferenceTokenPort { idToken },
                endpointsPort = ProvidedEndpointsPort { name -> "https://example.test/$name" },
                okHttpClient = okHttpClient,
                snapshotFetcher = fetcher,
            )
    }

    private fun stubCreateCallable(): Pair<HttpsCallableReference, Map<String, String>> {
        val callable = mockk<HttpsCallableReference>(relaxed = true)
        val result = mockk<HttpsCallableResult>(relaxed = true)
        val data = mapOf("shareId" to "share123", "shareUrl" to "https://enclave-app.com/share/share123")
        every { functions.getHttpsCallable("createShareSnapshot") } returns callable
        every { callable.call(any()) } returns Tasks.forResult(result)
        every { result.getData() } returns data
        return callable to data
    }

    private fun message(
        text: String = "Hello",
        chatId: ChatId = ChatId("chat1"),
        content: Content = Content(text = text),
    ): Message =
        Message(
            id = MessageId("msg1"),
            chatId = chatId,
            content = content,
            role = Role.USER,
            createdAt = 1000L,
        )

    @Test
    fun `shareChat sends media bytesB64 to createShareSnapshot and returns url without key fragment`() =
        runTest {
            val imageBytes = ByteArray(100) { it.toByte() }
            studioRepository.mediaBytes["file://image.jpg"] = imageBytes
            val (callable, _) = stubCreateCallable()
            val requestSlot = slot<Map<String, Any>>()
            every { callable.call(capture(requestSlot)) } returns
                Tasks.forResult(mockk<HttpsCallableResult>(relaxed = true).also { result ->
                    every { result.getData() } returns
                        mapOf("shareId" to "share123", "shareUrl" to "https://enclave-app.com/share/share123")
                })

            val sharedChat =
                repository.shareChat(
                    listOf(message(content = Content(text = "Hello", imageUris = listOf("file://image.jpg")))),
                )

            verify { functions.getHttpsCallable("createShareSnapshot") }
            assertEquals("share123", sharedChat.id)
            assertEquals("https://enclave-app.com/share/share123", sharedChat.shareUrl)
            assertFalse(sharedChat.shareUrl.contains("#key="))
            val wireMedia = requestSlot.captured["media"] as List<*>
            val wireEntry = wireMedia.single() as Map<*, *>
            assertEquals("image/jpeg", wireEntry["mime"])
            assertTrue(imageBytes.contentEquals(Base64.getDecoder().decode(wireEntry["bytesB64"] as String)))
            // Payload media stays a plain reference; bytes travel only in the wire media list.
            val payloadDto = Json.decodeFromString<SharedChatDto>(requestSlot.captured["payloadJson"] as String)
            assertEquals("Hello", payloadDto.messages.single().content)
            assertNull(payloadDto.media.single().bytesB64)
            assertEquals(
                Base64.getEncoder().encodeToString(imageBytes),
                sharedChat.media.single().bytesB64,
            )
            assertTrue(sharedChat.messages.single().attachedImageMediaIds.isNotEmpty())
        }

    @Test
    fun `shareChat enrolls user content once and retries when create fails failed-precondition`() =
        runTest {
            val (callable, _) = stubCreateCallable()
            val failedPrecondition = mockk<FirebaseFunctionsException>(relaxed = true)
            every { failedPrecondition.code } returns FirebaseFunctionsException.Code.FAILED_PRECONDITION
            val successResult = mockk<HttpsCallableResult>(relaxed = true)
            every { successResult.getData() } returns
                mapOf("shareId" to "share123", "shareUrl" to "https://enclave-app.com/share/share123")
            every { callable.call(any()) } returnsMany
                listOf(Tasks.forException(failedPrecondition), Tasks.forResult(successResult))

            val sharedChat = repository.shareChat(listOf(message()))

            assertEquals("share123", sharedChat.id)
            verify(exactly = 2) { callable.call(any()) }
            val enroll = enrollRequest
            assertEquals("https://example.test/userContentEnroll", enroll?.url.toString())
            assertEquals("Bearer test-token", enroll?.header("Authorization"))
            assertEquals("POST", enroll?.method)
        }

    @Test
    fun `shareChat without media sends empty wire media and includes sourceChatId in payload`() =
        runTest {
            val (callable, _) = stubCreateCallable()
            val requestSlot = slot<Map<String, Any>>()
            every { callable.call(capture(requestSlot)) } returns
                Tasks.forResult(mockk<HttpsCallableResult>(relaxed = true).also { result ->
                    every { result.getData() } returns
                        mapOf("shareId" to "share123", "shareUrl" to "https://enclave-app.com/share/share123")
                })

            val sharedChat = repository.shareChat(listOf(message()), ChatId("original-chat-99"))

            assertTrue((requestSlot.captured["media"] as List<*>).isEmpty())
            assertTrue(sharedChat.messages.single().attachedImageMediaIds.isEmpty())
            val payloadDto = Json.decodeFromString<SharedChatDto>(requestSlot.captured["payloadJson"] as String)
            assertEquals("original-chat-99", payloadDto.sourceChatId)
            assertEquals("original-chat-99", sharedChat.sourceChatId)
        }

    @Test
    fun `shareChat with file attachment inlines content`() =
        runTest {
            stubCreateCallable()
            val sharedChat =
                repository.shareChat(
                    listOf(
                        message(
                            content =
                                Content(
                                    text = "Attached",
                                    fileAttachments =
                                        listOf(
                                            com.browntowndev.enclave.domain.model.chat.FileAttachment(
                                                name = "test.txt",
                                                content = "file content",
                                            ),
                                        ),
                                ),
                        ),
                    ),
                )

            assertEquals("test.txt", sharedChat.messages.single().fileAttachments.single().name)
        }

    @Test
    fun `getSharedChat attaches server media bytes by position and remaps ids`() =
        runTest {
            val imageBytes = byteArrayOf(1, 2, 3, 4)
            val payload =
                SharedChat(
                    id = "",
                    messages =
                        listOf(
                            SharedMessage(
                                role = "user",
                                content = "Hello",
                                timestamp = 1000L,
                                attachedImageMediaIds = listOf("media-1", "unknown-9"),
                                generatedMediaIds = listOf("media-1"),
                            ),
                        ),
                    media = listOf(SharedMedia(id = "media-1", mediaType = "IMAGE", originalMime = "image/jpeg")),
                    createdAt = 1000L,
                    expiresAt = 2000L,
                    shareUrl = "",
                )
            fetcher.result =
                ShareSnapshotFetch.Found(
                    payloadJson = Json.encodeToString(payload.toDto()),
                    media =
                        listOf(
                            ShareSnapshotFetch.ServerMedia(
                                id = "server-media-1",
                                mime = "image/png",
                                bytesB64 = Base64.getEncoder().encodeToString(imageBytes),
                            ),
                        ),
                    createdAt = 111L,
                    expiresAt = 222L,
                )

            val result = repository.getSharedChat("share123")

            assertEquals(listOf("share123"), fetcher.calls)
            assertEquals("share123", result?.id)
            assertEquals(111L, result?.createdAt)
            assertEquals(222L, result?.expiresAt)
            assertEquals("Hello", result?.messages?.single()?.content)
            assertEquals("https://enclave-app.com/share/share123", result?.shareUrl)
            assertEquals("server-media-1", result?.media?.single()?.id)
            assertEquals(Base64.getEncoder().encodeToString(imageBytes), result?.media?.single()?.bytesB64)
            assertEquals("image/png", result?.media?.single()?.originalMime)
            assertEquals(
                listOf("server-media-1", "unknown-9"),
                result?.messages?.single()?.attachedImageMediaIds,
            )
            assertEquals(listOf("server-media-1"), result?.messages?.single()?.generatedMediaIds)
        }

    @Test
    fun `getSharedChat returns null when snapshot is not found`() =
        runTest {
            fetcher.result = ShareSnapshotFetch.NotFound

            assertNull(repository.getSharedChat("missing"))
            assertEquals(listOf("missing"), fetcher.calls)
        }

    @Test
    fun `legacy payload without optional fields decodes through DTO to domain defaults`() {
        val legacyJson =
            """
            {
                "id": "legacy-share",
                "messages": [
                    {
                        "role": "user",
                        "content": "hello",
                        "timestamp": 1000
                    }
                ],
                "media": [
                    {
                        "id": "media-1",
                        "mediaType": "IMAGE",
                        "originalMime": "image/jpeg"
                    }
                ],
                "createdAt": 1000,
                "expiresAt": 2000,
                "shareUrl": ""
            }
            """.trimIndent()

        val decoded = Json.decodeFromString<SharedChatDto>(legacyJson).toDomain()

        assertEquals("legacy-share", decoded.id)
        assertNull(decoded.sourceChatId)
        assertEquals("", decoded.messages.single().modelDisplayName)
        assertNull(decoded.media.single().bytesB64)

        val withoutMediaJson = """{"id":"legacy2","messages":[],"createdAt":1,"expiresAt":2,"shareUrl":""}"""
        assertTrue(Json.decodeFromString<SharedChatDto>(withoutMediaJson).toDomain().media.isEmpty())
    }

    @Test
    fun `DTO encoding omits default values and carries bytesB64 when set`() {
        val domain =
            SharedChat(
                id = "share-1",
                messages =
                    listOf(
                        SharedMessage(
                            role = "user",
                            content = "hello",
                            timestamp = 1000L,
                            fileAttachments = listOf(SharedFileAttachment(name = "a.txt", content = "hi")),
                        ),
                    ),
                media =
                    listOf(
                        SharedMedia(
                            id = "media-1",
                            mediaType = "IMAGE",
                            bytesB64 = "AQID",
                            originalMime = "image/jpeg",
                        ),
                    ),
                createdAt = 1000L,
                expiresAt = 2000L,
                shareUrl = "",
                sourceChatId = "chat-1",
            )

        val json = Json.encodeToString(domain.toDto())

        assertTrue(json.contains("\"sourceChatId\":\"chat-1\""))
        assertTrue(json.contains("\"bytesB64\":\"AQID\""))
        assertFalse(json.contains("\"modelDisplayName\""))
        assertFalse(json.contains("\"attachedImageMediaIds\""))
        assertFalse(json.contains("storagePath"))
        assertEquals(domain, Json.decodeFromString<SharedChatDto>(json).toDomain())
    }

    private fun successTask(): Task<HttpsCallableResult> {
        val result = mockk<HttpsCallableResult>(relaxed = true)
        every { result.getData() } returns
            mapOf("shareId" to "share123", "shareUrl" to "https://enclave-app.com/share/share123")
        return Tasks.forResult(result)
    }

    private fun failureTask(code: FirebaseFunctionsException.Code): Task<HttpsCallableResult> {
        val error = mockk<FirebaseFunctionsException>(relaxed = true)
        every { error.code } returns code
        return Tasks.forException(error)
    }

    private fun stubCallableSequence(vararg tasks: Task<HttpsCallableResult>): HttpsCallableReference {
        val callable = mockk<HttpsCallableReference>(relaxed = true)
        every { functions.getHttpsCallable("createShareSnapshot") } returns callable
        every { callable.call(any()) } returnsMany tasks.toList()
        return callable
    }

    @Test
    fun `shareChat sends generated media refs and wire bytes`() =
        runTest {
            val generatedBytes = byteArrayOf(9, 8, 7)
            studioRepository.mediaBytes["file://generated.jpg"] = generatedBytes
            val (callable, _) = stubCreateCallable()
            val requestSlot = slot<Map<String, Any>>()
            every { callable.call(capture(requestSlot)) } returns successTask()

            val sharedChat =
                repository.shareChat(
                    listOf(
                        message(
                            content = Content(text = "Gen", generatedMediaUris = listOf("file://generated.jpg")),
                        ),
                    ),
                )

            val wireMedia = requestSlot.captured["media"] as List<*>
            val wireEntry = wireMedia.single() as Map<*, *>
            assertTrue(generatedBytes.contentEquals(Base64.getDecoder().decode(wireEntry["bytesB64"] as String)))
            assertEquals(listOf(sharedChat.media.single().id), sharedChat.messages.single().generatedMediaIds)
            assertEquals(
                Base64.getEncoder().encodeToString(generatedBytes),
                sharedChat.media.single().bytesB64,
            )
        }

    @Test
    fun `shareChat with null sourceChatId sends null in payload`() =
        runTest {
            val (callable, _) = stubCreateCallable()
            val requestSlot = slot<Map<String, Any>>()
            every { callable.call(capture(requestSlot)) } returns successTask()

            val sharedChat = repository.shareChat(listOf(message()))

            assertNull(sharedChat.sourceChatId)
            val payloadDto = Json.decodeFromString<SharedChatDto>(requestSlot.captured["payloadJson"] as String)
            assertNull(payloadDto.sourceChatId)
        }

    @Test
    fun `shareChat oversize media item fails before any callable invocation`() =
        runTest {
            studioRepository.mediaBytes["file://big.jpg"] = ByteArray(4 * 1024 * 1024 + 1)
            val (callable, _) = stubCreateCallable()

            var thrown: Exception? = null
            try {
                repository.shareChat(
                    listOf(message(content = Content(text = "Big", imageUris = listOf("file://big.jpg")))),
                )
            } catch (e: Exception) {
                thrown = e
            }

            assertTrue(thrown is UpstreamProviderException, "expected UpstreamProviderException, got $thrown")
            assertTrue(thrown?.message?.contains("4 MiB") == true, "message was ${thrown?.message}")
            verify(exactly = 0) { callable.call(any()) }
        }

    @Test
    fun `shareChat too many media items fails before any callable invocation`() =
        runTest {
            val uris = (0 until 51).map { index -> "file://many$index.jpg" }
            uris.forEach { uri -> studioRepository.mediaBytes[uri] = byteArrayOf(1) }
            val (callable, _) = stubCreateCallable()

            var thrown: Exception? = null
            try {
                repository.shareChat(listOf(message(content = Content(text = "Many", imageUris = uris))))
            } catch (e: Exception) {
                thrown = e
            }

            assertTrue(thrown is UpstreamProviderException, "expected UpstreamProviderException, got $thrown")
            verify(exactly = 0) { callable.call(any()) }
        }

    @Test
    fun `shareChat excludes empty-bytes media from wire and message refs`() =
        runTest {
            studioRepository.mediaBytes["file://empty.jpg"] = ByteArray(0)
            studioRepository.mediaBytes["file://real.jpg"] = byteArrayOf(5, 6)
            val (callable, _) = stubCreateCallable()
            val requestSlot = slot<Map<String, Any>>()
            every { callable.call(capture(requestSlot)) } returns successTask()

            val sharedChat =
                repository.shareChat(
                    listOf(
                        message(
                            content =
                                Content(
                                    text = "Mixed",
                                    imageUris = listOf("file://empty.jpg", "file://real.jpg"),
                                ),
                        ),
                    ),
                )

            assertEquals(1, (requestSlot.captured["media"] as List<*>).size)
            assertEquals(1, sharedChat.media.size)
            assertEquals(listOf(sharedChat.media.single().id), sharedChat.messages.single().attachedImageMediaIds)
        }

    @Test
    fun `shareChat unknown extension falls back to jpeg wire mime`() =
        runTest {
            studioRepository.mediaBytes["file://image.unknownext99"] = byteArrayOf(1, 2)
            val (callable, _) = stubCreateCallable()
            val requestSlot = slot<Map<String, Any>>()
            every { callable.call(capture(requestSlot)) } returns successTask()

            val sharedChat =
                repository.shareChat(
                    listOf(
                        message(
                            content = Content(text = "Odd", imageUris = listOf("file://image.unknownext99")),
                        ),
                    ),
                )

            val wireEntry = (requestSlot.captured["media"] as List<*>).single() as Map<*, *>
            assertEquals("image/jpeg", wireEntry["mime"])
            assertEquals("image/jpeg", sharedChat.media.single().originalMime)
        }

    @Test
    fun `shareChat blank token enroll fails without retrying callable`() =
        runTest {
            idToken = "   "
            val callable =
                stubCallableSequence(failureTask(FirebaseFunctionsException.Code.FAILED_PRECONDITION))

            var thrown: Exception? = null
            try {
                repository.shareChat(listOf(message()))
            } catch (e: Exception) {
                thrown = e
            }

            assertTrue(thrown?.message?.contains("must be logged in") == true, "message was ${thrown?.message}")
            verify(exactly = 1) { callable.call(any()) }
            assertNull(enrollRequest)
        }

    @Test
    fun `shareChat enroll non-2xx propagates without retrying callable`() =
        runTest {
            enrollResponseCode = 500
            val callable =
                stubCallableSequence(failureTask(FirebaseFunctionsException.Code.FAILED_PRECONDITION))

            var thrown: Exception? = null
            try {
                repository.shareChat(listOf(message()))
            } catch (e: Exception) {
                thrown = e
            }

            assertTrue(thrown is UpstreamProviderException, "expected UpstreamProviderException, got $thrown")
            assertTrue(enrollRequest != null)
            verify(exactly = 1) { callable.call(any()) }
        }

    @Test
    fun `shareChat second failed-precondition after enroll propagates`() =
        runTest {
            val callable =
                stubCallableSequence(
                    failureTask(FirebaseFunctionsException.Code.FAILED_PRECONDITION),
                    failureTask(FirebaseFunctionsException.Code.FAILED_PRECONDITION),
                )

            var thrown: Exception? = null
            try {
                repository.shareChat(listOf(message()))
            } catch (e: Exception) {
                thrown = e
            }

            assertTrue(thrown is UpstreamProviderException, "expected UpstreamProviderException, got $thrown")
            assertTrue(enrollRequest != null)
            verify(exactly = 2) { callable.call(any()) }
        }

    @Test
    fun `shareChat non-failed-precondition failure does not enroll`() =
        runTest {
            val callable = stubCallableSequence(failureTask(FirebaseFunctionsException.Code.INTERNAL))

            var thrown: Exception? = null
            try {
                repository.shareChat(listOf(message()))
            } catch (e: Exception) {
                thrown = e
            }

            assertTrue(thrown is UpstreamProviderException, "expected UpstreamProviderException, got $thrown")
            assertNull(enrollRequest)
            verify(exactly = 1) { callable.call(any()) }
        }
}
