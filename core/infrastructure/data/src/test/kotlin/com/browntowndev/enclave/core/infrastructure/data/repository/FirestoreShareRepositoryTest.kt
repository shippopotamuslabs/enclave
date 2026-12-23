@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore / Functions / Storage SDK surface, which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.domain.exception.SubscriptionRequiredException
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.domain.model.share.SharedFileAttachment
import com.browntowndev.enclave.domain.model.share.SharedMedia
import com.browntowndev.enclave.domain.model.share.SharedMessage
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verifyOrder
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class FirestoreShareRepositoryTest {
    private val firestore = mockk<FirebaseFirestore>(relaxed = true)
    private val functions = mockk<FirebaseFunctions>(relaxed = true)
    private val storage = mockk<FirebaseStorage>(relaxed = true)
    private val studioRepository = FakeStudioPort()
    private val loggingPort = FakeLoggingPort()
    private lateinit var repository: FirestoreShareRepository

    @BeforeEach
    fun setup() {
        val storageRef = mockk<com.google.firebase.storage.StorageReference>(relaxed = true)
        val uploadTask = mockk<com.google.firebase.storage.UploadTask>(relaxed = true)
        every { storage.getReference(any<String>()) } returns storageRef
        every { storageRef.putBytes(any<ByteArray>()) } returns uploadTask
        every { storageRef.putBytes(any<ByteArray>(), any<StorageMetadata>()) } returns uploadTask
        every { uploadTask.isComplete } returns true
        every { uploadTask.isSuccessful } returns true
        every { uploadTask.exception } returns null
        every { uploadTask.result } returns mockk(relaxed = true)

        val initCallable = mockk<HttpsCallableReference>(relaxed = true)
        val initResult = mockk<HttpsCallableResult>(relaxed = true)
        every { functions.getHttpsCallable("initSharedChatUpload") } returns initCallable
        every { initCallable.call(any()) } returns Tasks.forResult(initResult)
        every { initResult.getData() } returns serverResultData()

        repository =
            FirestoreShareRepository(
                firestore,
                functions,
                storage,
                studioRepository,
                loggingPort,
                FakeEntitlementPort(EntitlementState.Entitled()),
            )
    }

    @Test
    fun `shareChat with attached image uploads to storage and includes mediaId`() =
        runTest {
            val messages =
                listOf(
                    Message(
                        id = MessageId("msg1"),
                        chatId = ChatId("chat1"),
                        content = Content(text = "Hello", imageUris = listOf("file://image.jpg")),
                        role = Role.USER,
                        createdAt = 1000L,
                    ),
                )
            val imageBytes = ByteArray(100)
            studioRepository.mediaBytes["file://image.jpg"] = imageBytes

            val storageRef = storage.getReference("shared_chat_media/share123/media")
            val metadataSlot = slot<StorageMetadata>()
            every { storageRef.putBytes(any<ByteArray>(), capture(metadataSlot)) } returns
                mockk<com.google.firebase.storage.UploadTask>(relaxed = true).apply {
                    every { isComplete } returns true
                    every { isSuccessful } returns true
                    every { exception } returns null
                    every { result } returns mockk(relaxed = true)
                }

            val initCallable = functions.getHttpsCallable("initSharedChatUpload")
            val callable = mockk<HttpsCallableReference>(relaxed = true)
            val result = mockk<HttpsCallableResult>(relaxed = true)
            every { functions.getHttpsCallable("uploadSharedChat") } returns callable
            every { callable.call(any()) } returns Tasks.forResult(result)
            every { result.getData() } returns serverResultData()

            val sharedChat = repository.shareChat(messages)

            assertEquals("share123", sharedChat.id)
            assertEquals("application/octet-stream", metadataSlot.captured.contentType)
            verifyOrder {
                initCallable.call(any())
                storage.getReference(match { it.startsWith("shared_chat_media/share123/") })
                storageRef.putBytes(any<ByteArray>(), any<StorageMetadata>())
                callable.call(any())
            }
            assertTrue(
                sharedChat.messages
                    .first()
                    .attachedImageMediaIds
                    .isNotEmpty(),
            )
        }

    @Test
    fun `shareChat with empty media includes no mediaIds`() =
        runTest {
            val messages =
                listOf(
                    Message(
                        id = MessageId("msg1"),
                        chatId = ChatId("chat1"),
                        content = Content(text = "Hello"),
                        role = Role.USER,
                        createdAt = 1000L,
                    ),
                )

            val callable = mockk<HttpsCallableReference>(relaxed = true)
            val result = mockk<HttpsCallableResult>(relaxed = true)
            every { functions.getHttpsCallable("uploadSharedChat") } returns callable
            every { callable.call(any()) } returns Tasks.forResult(result)
            every { result.getData() } returns serverResultData()

            val sharedChat = repository.shareChat(messages)

            assertTrue(
                sharedChat.messages
                    .first()
                    .attachedImageMediaIds
                    .isEmpty(),
            )
            assertTrue(
                sharedChat.messages
                    .first()
                    .generatedMediaIds
                    .isEmpty(),
            )
        }

    @Test
    fun `shareChat with NotEntitled throws before any storage upload`() =
        runTest {
            val blockedRepository =
                FirestoreShareRepository(
                    firestore,
                    functions,
                    storage,
                    studioRepository,
                    loggingPort,
                    FakeEntitlementPort(EntitlementState.NotEntitled),
                )
            val messages =
                listOf(
                    Message(
                        id = MessageId("msg1"),
                        chatId = ChatId("chat1"),
                        content = Content(text = "Hello", imageUris = listOf("file://image.jpg")),
                        role = Role.USER,
                        createdAt = 1000L,
                    ),
                )
            studioRepository.mediaBytes["file://image.jpg"] = ByteArray(100)

            var thrown: SubscriptionRequiredException? = null
            try {
                blockedRepository.shareChat(messages)
            } catch (e: SubscriptionRequiredException) {
                thrown = e
            }
            assertNotNull(thrown)
            io.mockk.verify(exactly = 0) { storage.getReference(any<String>()) }
        }

    @Test
    fun `getSharedChat returns null when decryption key is missing`() =
        runTest {
            val mockDoc = mockk<com.google.firebase.firestore.DocumentSnapshot>(relaxed = true)
            val docRef = mockk<com.google.firebase.firestore.DocumentReference>(relaxed = true)
            val collection = mockk<com.google.firebase.firestore.CollectionReference>(relaxed = true)

            every { firestore.collection("shared_chats") } returns collection
            every { collection.document(any()) } returns docRef
            every { docRef.get() } returns Tasks.forResult(mockDoc)
            every { mockDoc.exists() } returns true

            val result = repository.getSharedChat("share123", null)
            assertEquals(null, result)
        }

    @Test
    fun `getSharedChat returns null on decryption failure instead of an empty chat`() =
        runTest {
            val mockDoc = mockk<com.google.firebase.firestore.DocumentSnapshot>(relaxed = true)
            val docRef = mockk<com.google.firebase.firestore.DocumentReference>(relaxed = true)
            val collection = mockk<com.google.firebase.firestore.CollectionReference>(relaxed = true)

            every { firestore.collection("shared_chats") } returns collection
            every { collection.document("share123") } returns docRef
            every { docRef.get() } returns Tasks.forResult(mockDoc)
            every { mockDoc.exists() } returns true
            every { mockDoc.getString("encryptedPayload") } returns "not-valid-base64!!!"
            every { mockDoc.getString("iv") } returns "also-not-valid!!!"

            val result = repository.getSharedChat("share123", "a2V5")

            assertEquals(null, result)
        }

    @Test
    fun `shareChat encrypts payload with url safe one time key and getSharedChat decrypts it`() =
        runTest {
            val messages =
                listOf(
                    Message(
                        id = MessageId("msg1"),
                        chatId = ChatId("chat1"),
                        content = Content(text = "Encrypted hello"),
                        role = Role.USER,
                        createdAt = 1000L,
                    ),
                )

            val callable = mockk<HttpsCallableReference>(relaxed = true)
            val result = mockk<HttpsCallableResult>(relaxed = true)
            val uploadPayload = slot<Map<String, Any>>()
            every { functions.getHttpsCallable("uploadSharedChat") } returns callable
            every { callable.call(capture(uploadPayload)) } returns Tasks.forResult(result)
            every { result.getData() } returns serverResultData()

            val sharedChat = repository.shareChat(messages)
            val shareUri = java.net.URI(sharedChat.shareUrl)
            val oneTimeKey = shareUri.rawFragment?.removePrefix("key=") ?: ""

            assertTrue(sharedChat.shareUrl.startsWith("https://enclave-app.com/share/share123#key="))
            assertEquals(null, shareUri.rawQuery)
            assertTrue(!sharedChat.shareUrl.contains("?key="))
            assertTrue(!sharedChat.shareUrl.contains("&key="))
            assertTrue(oneTimeKey.isNotBlank())
            assertEquals("aes-gcm-v1", uploadPayload.captured["encryptionVersion"])
            assertNotNull(uploadPayload.captured["encryptedPayload"])
            assertNotNull(uploadPayload.captured["iv"])

            val mockDoc = mockk<com.google.firebase.firestore.DocumentSnapshot>(relaxed = true)
            val docRef = mockk<com.google.firebase.firestore.DocumentReference>(relaxed = true)
            val collection = mockk<com.google.firebase.firestore.CollectionReference>(relaxed = true)
            every { firestore.collection("shared_chats") } returns collection
            every { collection.document("share123") } returns docRef
            every { docRef.get() } returns Tasks.forResult(mockDoc)
            every { mockDoc.exists() } returns true
            every { mockDoc.getString("encryptedPayload") } returns
                uploadPayload.captured.getValue("encryptedPayload") as String
            every { mockDoc.getString("iv") } returns uploadPayload.captured.getValue("iv") as String

            val decrypted = repository.getSharedChat("share123", oneTimeKey)

            assertNotNull(decrypted)
            assertEquals("Encrypted hello", decrypted?.messages?.single()?.content)

            val payloadDto =
                Json.decodeFromString<SharedChatDto>(
                    decryptPayloadJson(uploadPayload.captured, oneTimeKey),
                )
            assertEquals("Encrypted hello", payloadDto.messages.single().content)
            assertEquals(
                "Encrypted hello",
                payloadDto
                    .toDomain()
                    .messages
                    .single()
                    .content,
            )
        }

    @Test
    fun `shareChat with generated media uploads to storage`() =
        runTest {
            val messages =
                listOf(
                    Message(
                        id = MessageId("msg1"),
                        chatId = ChatId("chat1"),
                        content = Content(text = "Generated", generatedMediaUris = listOf("file://gen.jpg")),
                        role = Role.ASSISTANT,
                        createdAt = 1000L,
                    ),
                )
            studioRepository.mediaBytes["file://gen.jpg"] = ByteArray(100)

            val callable = mockk<HttpsCallableReference>(relaxed = true)
            val result = mockk<HttpsCallableResult>(relaxed = true)
            every { functions.getHttpsCallable("uploadSharedChat") } returns callable
            every { callable.call(any()) } returns Tasks.forResult(result)
            every { result.getData() } returns serverResultData()

            val sharedChat = repository.shareChat(messages)

            assertTrue(
                sharedChat.messages
                    .first()
                    .generatedMediaIds
                    .isNotEmpty(),
            )
        }

    @Test
    fun `shareChat with chatId includes sourceChatId in encrypted payload and getSharedChat recovers it`() =
        runTest {
            val sourceChatId = ChatId("original-chat-99")
            val messages =
                listOf(
                    Message(
                        id = MessageId("msg1"),
                        chatId = sourceChatId,
                        content = Content(text = "Hello"),
                        role = Role.USER,
                        createdAt = 1000L,
                    ),
                )

            val callable = mockk<HttpsCallableReference>(relaxed = true)
            val result = mockk<HttpsCallableResult>(relaxed = true)
            val uploadPayload = slot<Map<String, Any>>()
            every { functions.getHttpsCallable("uploadSharedChat") } returns callable
            every { callable.call(capture(uploadPayload)) } returns Tasks.forResult(result)
            every { result.getData() } returns serverResultData()

            val sharedChat = repository.shareChat(messages, sourceChatId)
            val oneTimeKey = sharedChat.shareUrl.substringAfter("#key=")

            val mockDoc = mockk<com.google.firebase.firestore.DocumentSnapshot>(relaxed = true)
            val docRef = mockk<com.google.firebase.firestore.DocumentReference>(relaxed = true)
            val collection = mockk<com.google.firebase.firestore.CollectionReference>(relaxed = true)
            every { firestore.collection("shared_chats") } returns collection
            every { collection.document("share123") } returns docRef
            every { docRef.get() } returns Tasks.forResult(mockDoc)
            every { mockDoc.exists() } returns true
            every { mockDoc.getString("encryptedPayload") } returns
                uploadPayload.captured.getValue("encryptedPayload") as String
            every { mockDoc.getString("iv") } returns uploadPayload.captured.getValue("iv") as String

            val decrypted = repository.getSharedChat("share123", oneTimeKey)

            assertEquals(sourceChatId.value, decrypted?.sourceChatId)

            val payloadDto =
                Json.decodeFromString<SharedChatDto>(
                    decryptPayloadJson(uploadPayload.captured, oneTimeKey),
                )
            assertEquals(sourceChatId.value, payloadDto.sourceChatId)
            assertEquals(sourceChatId.value, payloadDto.toDomain().sourceChatId)
        }

    @Test
    fun `shareChat without chatId has null sourceChatId`() =
        runTest {
            val messages =
                listOf(
                    Message(
                        id = MessageId("msg1"),
                        chatId = ChatId("chat1"),
                        content = Content(text = "Hello"),
                        role = Role.USER,
                        createdAt = 1000L,
                    ),
                )

            val callable = mockk<HttpsCallableReference>(relaxed = true)
            val result = mockk<HttpsCallableResult>(relaxed = true)
            val uploadPayload = slot<Map<String, Any>>()
            every { functions.getHttpsCallable("uploadSharedChat") } returns callable
            every { callable.call(capture(uploadPayload)) } returns Tasks.forResult(result)
            every { result.getData() } returns serverResultData()

            val sharedChat = repository.shareChat(messages, null)
            val oneTimeKey = sharedChat.shareUrl.substringAfter("#key=")

            val mockDoc = mockk<com.google.firebase.firestore.DocumentSnapshot>(relaxed = true)
            val docRef = mockk<com.google.firebase.firestore.DocumentReference>(relaxed = true)
            val collection = mockk<com.google.firebase.firestore.CollectionReference>(relaxed = true)
            every { firestore.collection("shared_chats") } returns collection
            every { collection.document("share123") } returns docRef
            every { docRef.get() } returns Tasks.forResult(mockDoc)
            every { mockDoc.exists() } returns true
            every { mockDoc.getString("encryptedPayload") } returns
                uploadPayload.captured.getValue("encryptedPayload") as String
            every { mockDoc.getString("iv") } returns uploadPayload.captured.getValue("iv") as String

            val decrypted = repository.getSharedChat("share123", oneTimeKey)

            assertEquals(null, decrypted?.sourceChatId)
        }

    @Test
    fun `shareChat with file attachment inlines content`() =
        runTest {
            val messages =
                listOf(
                    Message(
                        id = MessageId("msg1"),
                        chatId = ChatId("chat1"),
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
                        role = Role.USER,
                        createdAt = 1000L,
                    ),
                )

            val callable = mockk<HttpsCallableReference>(relaxed = true)
            val result = mockk<HttpsCallableResult>(relaxed = true)
            every { functions.getHttpsCallable("uploadSharedChat") } returns callable
            every { callable.call(any()) } returns Tasks.forResult(result)
            every { result.getData() } returns serverResultData()

            val sharedChat = repository.shareChat(messages)

            assertTrue(
                sharedChat.messages
                    .first()
                    .fileAttachments
                    .isNotEmpty(),
            )
            assertEquals(
                "test.txt",
                sharedChat.messages
                    .first()
                    .fileAttachments
                    .first()
                    .name,
            )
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
        assertEquals(null, decoded.sourceChatId)
        val message = decoded.messages.single()
        assertEquals("", message.modelDisplayName)
        assertTrue(message.attachedImageMediaIds.isEmpty())
        assertTrue(message.generatedMediaIds.isEmpty())
        assertTrue(message.fileAttachments.isEmpty())
        val media = decoded.media.single()
        assertEquals(null, media.encryptedBytes)
        assertEquals(null, media.storagePath)

        val withoutMediaJson =
            """{"id":"legacy2","messages":[],"createdAt":1,"expiresAt":2,"shareUrl":""}"""
        assertTrue(
            Json
                .decodeFromString<SharedChatDto>(withoutMediaJson)
                .toDomain()
                .media
                .isEmpty(),
        )
    }

    @Test
    fun `DTO encoding omits default values like the pre-refactor payload`() {
        val domain =
            SharedChat(
                id = "share-1",
                messages =
                    listOf(
                        SharedMessage(
                            role = "user",
                            content = "hello",
                            timestamp = 1000L,
                            fileAttachments =
                                listOf(
                                    SharedFileAttachment(name = "a.txt", content = "hi"),
                                ),
                        ),
                    ),
                media =
                    listOf(
                        SharedMedia(
                            id = "media-1",
                            mediaType = "IMAGE",
                            storagePath = "shared_chat_media/share-1/media-1",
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
        assertTrue(
            json.contains("\"storagePath\":\"shared_chat_media/share-1/media-1\""),
        )
        assertFalse(json.contains("\"modelDisplayName\""))
        assertFalse(json.contains("\"attachedImageMediaIds\""))
        assertFalse(json.contains("\"generatedMediaIds\""))
        assertFalse(json.contains("\"encryptedBytes\""))
        assertEquals(domain, Json.decodeFromString<SharedChatDto>(json).toDomain())
    }

    private fun decryptPayloadJson(
        uploadPayload: Map<String, Any>,
        oneTimeKey: String,
    ): String {
        val keyBytes = Base64.getUrlDecoder().decode(oneTimeKey)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(
                128,
                Base64.getDecoder().decode(uploadPayload.getValue("iv") as String),
            ),
        )
        val plaintext =
            cipher.doFinal(
                Base64.getDecoder().decode(uploadPayload.getValue("encryptedPayload") as String),
            )
        return String(plaintext, StandardCharsets.UTF_8)
    }

    private fun serverResultData(): Map<String, String> =
        mapOf(
            "shareId" to "share123",
            "shareUrl" to "https://enclave-app.com/share/share123",
        )
}
