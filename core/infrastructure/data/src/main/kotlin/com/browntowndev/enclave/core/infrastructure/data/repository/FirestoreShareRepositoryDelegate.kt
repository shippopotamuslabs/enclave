package com.browntowndev.enclave.core.infrastructure.data.repository

import android.webkit.MimeTypeMap
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.domain.model.share.SharedFileAttachment
import com.browntowndev.enclave.domain.model.share.SharedMedia
import com.browntowndev.enclave.domain.model.share.SharedMessage
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.UUID

internal val SHARE_MEDIA_MIME_ALLOWLIST =
    setOf(
        "image/png",
        "image/jpeg",
        "image/gif",
        "image/webp",
        "image/avif",
        "video/mp4",
        "video/webm",
        "audio/mpeg",
        "audio/wav",
        "audio/x-wav",
        "audio/ogg",
    )

internal const val FIRESTORE_SHARE_REPOSITORY_TAG = "FirestoreShareRepo"

/** Derives the wire mime from the uri extension (ENC-1379 fix6); unknown extensions fall back to image/jpeg. */
internal fun deriveShareMediaMime(uri: String): String {
    val derived =
        try {
            MimeTypeMap.getSingleton()
                ?.getMimeTypeFromExtension(uri.substringAfterLast('.', "").lowercase())
        } catch (e: Exception) {
            DebugLog.w(FIRESTORE_SHARE_REPOSITORY_TAG, "mime lookup failed; using fallback", e)
            null
        }
    return derived?.lowercase()?.takeIf { it in SHARE_MEDIA_MIME_ALLOWLIST } ?: "image/jpeg"
}

internal class FirestoreShareRepositoryDelegate(
    private val functions: FirebaseFunctions,
    private val studioRepository: StudioPort,
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointsPort: ProvidedEndpointsPort,
    private val okHttpClient: OkHttpClient,
    private val snapshotFetcher: ShareSnapshotFetcher,
) {
    suspend fun shareChatInternal(
        messages: List<Message>,
        chatId: ChatId?,
    ): SharedChat {
        val mediaList = mutableListOf<SharedMedia>()
        val wireMedia = mutableListOf<Map<String, String>>()
        val mediaSizes = mutableListOf<Int>()
        val sharedMessages = buildSharedMessages(messages, mediaList, wireMedia, mediaSizes)
        validateMediaLimits(mediaList.size, mediaSizes)

        // The server assigns the share id, so the payload id/shareUrl stay blank here;
        // the returned chat carries the server values. Payload media entries are plain
        // references (bytes travel in the wire media list, not inside payloadJson).
        val payload =
            SharedChat(
                id = "",
                messages = sharedMessages,
                media = mediaList.map { it.copy(bytesB64 = null) },
                createdAt = System.currentTimeMillis(),
                expiresAt = System.currentTimeMillis() + SEVEN_DAYS_MS,
                shareUrl = "",
                sourceChatId = chatId?.value,
            )
        val payloadJson = Json.encodeToString(payload.toDto())
        require(payloadJson.length <= MAX_PAYLOAD_CHARS) {
            "Shared chat payload exceeds the $MAX_PAYLOAD_CHARS character limit."
        }
        val request =
            mapOf<String, Any>(
                "payloadJson" to payloadJson,
                "media" to wireMedia,
            )

        val data = requireNotNull(callCreateShareSnapshot(request)) { "createShareSnapshot returned no data." }
        @Suppress("UNCHECKED_CAST")
        val resultData = data as Map<String, Any>
        return payload.copy(
            id = resultData["shareId"] as String,
            shareUrl = resultData["shareUrl"] as String,
            media = mediaList,
        )
    }

    private fun validateMediaLimits(
        mediaCount: Int,
        mediaSizes: List<Int>,
    ) {
        require(mediaCount <= MAX_MEDIA_COUNT) {
            "Shared chat media exceeds the $MAX_MEDIA_COUNT item limit."
        }
        require(mediaSizes.none { it > MAX_MEDIA_BYTES }) {
            "Shared chat media item exceeds the ${MAX_MEDIA_BYTES / (1024 * 1024)} MiB limit."
        }
        require(mediaSizes.sum() <= MAX_TOTAL_MEDIA_BYTES) {
            "Shared chat total media exceeds the ${MAX_TOTAL_MEDIA_BYTES / (1024 * 1024)} MiB limit."
        }
    }

    private suspend fun callCreateShareSnapshot(request: Map<String, Any>): Any? {
        val callable = functions.getHttpsCallable(CREATE_SHARE_SNAPSHOT_FUNCTION)
        return try {
            callable.call(request).await().data
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            if (e.code != FirebaseFunctionsException.Code.FAILED_PRECONDITION) throw e
            enrollUserContent()
            callable.call(request).await().data
        }
    }

    /** Mirrors the BYOK vault onRequest pattern: bearer ID token, JSON POST to the Gen 2 URL (ENC-1379). */
    private suspend fun enrollUserContent() {
        val idToken =
            requireNotNull(tokenPort.idToken()?.takeIf { it.isNotBlank() }) {
                "User must be logged in to enroll user content."
            }
        val endpoint =
            requireNotNull(endpointsPort.url(USER_CONTENT_ENROLL_FUNCTION)) {
                "User content enrollment endpoint is not configured."
            }
        val request =
            Request
                .Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $idToken")
                .header("Accept", "application/json")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
        withContext(Dispatchers.IO) {
            val call = okHttpClient.newCall(request)
            currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("User content enrollment failed (${response.code}).")
                }
            }
        }
    }

    private suspend fun buildSharedMessages(
        messages: List<Message>,
        mediaList: MutableList<SharedMedia>,
        wireMedia: MutableList<Map<String, String>>,
        mediaSizes: MutableList<Int>,
    ): List<SharedMessage> =
        messages.map { message ->
            SharedMessage(
                role = message.role.name.lowercase(),
                content = message.content.text,
                timestamp = message.createdAt ?: System.currentTimeMillis(),
                modelDisplayName = message.modelType?.name ?: "",
                attachedImageMediaIds = collectMedia(message.content.imageUris, mediaList, wireMedia, mediaSizes),
                generatedMediaIds =
                    collectMedia(message.content.generatedMediaUris, mediaList, wireMedia, mediaSizes),
                fileAttachments =
                    message.content.fileAttachments.map { attachment ->
                        SharedFileAttachment(name = attachment.name, content = attachment.content)
                    },
            )
        }

    private suspend fun collectMedia(
        uris: List<String>,
        mediaList: MutableList<SharedMedia>,
        wireMedia: MutableList<Map<String, String>>,
        mediaSizes: MutableList<Int>,
    ): List<String> =
        uris.mapNotNull { uri ->
            val bytes = studioRepository.readMediaBytes(uri)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val mediaId = UUID.randomUUID().toString()
            val bytesB64 = Base64.getEncoder().encodeToString(bytes)
            val mime = deriveShareMediaMime(uri)
            mediaSizes.add(bytes.size)
            mediaList.add(
                SharedMedia(id = mediaId, mediaType = "IMAGE", bytesB64 = bytesB64, originalMime = mime),
            )
            wireMedia.add(mapOf("mime" to mime, "bytesB64" to bytesB64))
            mediaId
        }

    suspend fun getSharedChatInternal(shareId: String): SharedChat? {
        val fetched =
            when (val result = snapshotFetcher.fetch(shareId)) {
                is ShareSnapshotFetch.Found -> result
                ShareSnapshotFetch.NotFound -> return null
            }
        val payload = Json.decodeFromString<SharedChatDto>(fetched.payloadJson).toDomain()
        // ENC-1379 fix1: payload media and fetched media align positionally.
        if (payload.media.size != fetched.media.size) {
            throw IOException(
                "Share snapshot media count mismatch " +
                    "(${payload.media.size} payload vs ${fetched.media.size} server).",
            )
        }
        val idRemap =
            payload.media.mapIndexed { index, entry -> entry.id to fetched.media[index].id }.toMap()
        val remappedMessages =
            payload.messages.map { message ->
                message.copy(
                    attachedImageMediaIds = message.attachedImageMediaIds.map { idRemap[it] ?: it },
                    generatedMediaIds = message.generatedMediaIds.map { idRemap[it] ?: it },
                )
            }
        return payload.copy(
            id = shareId,
            shareUrl = "https://enclave-app.com/share/$shareId",
            createdAt = fetched.createdAt ?: payload.createdAt,
            expiresAt = fetched.expiresAt ?: payload.expiresAt,
            messages = remappedMessages,
            media =
                payload.media.mapIndexed { index, entry ->
                    val server = fetched.media[index]
                    entry.copy(
                        id = server.id,
                        bytesB64 = server.bytesB64,
                        originalMime = server.mime.ifBlank { entry.originalMime },
                    )
                },
        )
    }

    private companion object {
        const val CREATE_SHARE_SNAPSHOT_FUNCTION = "createShareSnapshot"
        const val USER_CONTENT_ENROLL_FUNCTION = "userContentEnroll"
        const val SEVEN_DAYS_MS = 7 * 24 * 60 * 60 * 1000L
        const val MAX_MEDIA_COUNT = 50
        const val MAX_MEDIA_BYTES = 4 * 1024 * 1024
        const val MAX_TOTAL_MEDIA_BYTES = 8 * 1024 * 1024
        const val MAX_PAYLOAD_CHARS = 1_000_000
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
