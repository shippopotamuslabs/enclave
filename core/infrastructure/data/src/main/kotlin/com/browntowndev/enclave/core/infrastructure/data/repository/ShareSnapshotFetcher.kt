package com.browntowndev.enclave.core.infrastructure.data.repository

import android.net.Uri
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Result of one snapshot fetch (ENC-1379): a missing, revoked, or expired share reads as [NotFound]. */
internal sealed interface ShareSnapshotFetch {
    data class Found(
        val payloadJson: String,
        val media: List<ServerMedia>,
        val createdAt: Long?,
        val expiresAt: Long?,
    ) : ShareSnapshotFetch

    data class ServerMedia(
        val id: String,
        val mime: String,
        val bytesB64: String,
    )

    data object NotFound : ShareSnapshotFetch
}

/** Fetches one snapshot by share id. Production reads `GET /share/{id}?format=json` over [HttpURLConnection]. */
internal fun interface ShareSnapshotFetcher {
    suspend fun fetch(shareId: String): ShareSnapshotFetch
}

internal class HttpShareSnapshotFetcher(
    private val endpointsPort: ProvidedEndpointsPort,
) : ShareSnapshotFetcher {
    override suspend fun fetch(shareId: String): ShareSnapshotFetch =
        withContext(Dispatchers.IO) {
            val base =
                endpointsPort.url("share/${Uri.encode(shareId)}")
                    ?: throw IOException("Share snapshot endpoint is not configured.")
            val connection = URL("$base?format=json").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.setRequestProperty("Accept", "application/json")
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_NOT_FOUND -> ShareSnapshotFetch.NotFound
                    HttpURLConnection.HTTP_OK ->
                        parseSnapshotBody(
                            connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) },
                        )
                    else -> throw IOException("Share snapshot fetch failed (${connection.responseCode}).")
                }
            } finally {
                connection.disconnect()
            }
        }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
    }
}

private fun requiredStringField(
    obj: JsonObject,
    field: String,
    message: String,
): String =
    (obj[field] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: throw IOException(message)

private fun parseServerMedia(entry: JsonElement): ShareSnapshotFetch.ServerMedia {
    val obj =
        entry as? JsonObject
            ?: throw IOException("Share snapshot media entry is not an object.")
    return ShareSnapshotFetch.ServerMedia(
        id = requiredStringField(obj, "id", "Share snapshot media entry has no id."),
        mime = requiredStringField(obj, "mime", "Share snapshot media entry has no mime."),
        bytesB64 =
            requiredStringField(obj, "bytesB64", "Share snapshot media entry has no bytesB64."),
    )
}

/**
 * Strict snapshot body parse (ENC-1379 fix2): a malformed body fails the
 * fetch with [IOException] instead of silently dropping media entries.
 */
internal fun parseSnapshotBody(body: String): ShareSnapshotFetch.Found {
    val root =
        try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            throw IOException("Share snapshot response is not valid JSON.", e)
        }
    val payloadJson = requiredStringField(root, "payloadJson", "Share snapshot response has no payloadJson.")
    val mediaElement = root["media"]
    val mediaArray =
        when {
            mediaElement == null || mediaElement is JsonNull -> emptyList()
            else ->
                mediaElement as? JsonArray
                    ?: throw IOException("Share snapshot media is not an array.")
        }
    val media = mediaArray.map { entry -> parseServerMedia(entry) }
    return ShareSnapshotFetch.Found(
        payloadJson = payloadJson,
        media = media,
        createdAt = (root["createdAt"] as? JsonPrimitive)?.longOrNull,
        expiresAt = (root["expiresAt"] as? JsonPrimitive)?.longOrNull,
    )
}
