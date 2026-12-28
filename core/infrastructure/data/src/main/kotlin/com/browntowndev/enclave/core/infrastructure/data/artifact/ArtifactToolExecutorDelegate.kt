package com.browntowndev.enclave.core.infrastructure.data.artifact

import com.browntowndev.enclave.application.port.docgen.DocumentValidationPort
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.AppendBlocksParams
import com.browntowndev.enclave.domain.model.inference.StartArtifactParams
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal class ArtifactToolExecutorDelegate(
    private val libraryItemDao: LibraryItemDao,
    private val documentValidation: DocumentValidationPort,
    private val healer: SensitivePersistenceSelfHealer,
    private val newArtifactDocumentId: () -> String,
    private val embedDelegate: ArtifactToolExecutorEmbedDelegate,
) {
    suspend fun startArtifact(
        params: StartArtifactParams,
        assistantMessageId: MessageId?,
    ): ToolExecutionResult {
        val messageId =
            assistantMessageId ?: return ToolExecutionResult(
                toolName = ToolDefinition.START_ARTIFACT.name,
                resultJson = """{"status":"error","message":"Missing assistantMessageId for start_artifact"}""",
            )

        val artifactId = newArtifactDocumentId()

        val rawJson =
            validatedInitialDocumentJson(params).getOrElse { cause ->
                return embedDelegate.documentSchemaViolationResult(
                    toolName = ToolDefinition.START_ARTIFACT.name,
                    phase = "initial_empty_document",
                    cause = cause,
                )
            }

        val entity =
            buildLibraryItemEntity(
                params = params,
                messageId = messageId,
                artifactId = artifactId,
                rawJson = rawJson,
            )

        libraryItemDao.insertItem(entity)

        return ToolExecutionResult(
            toolName = ToolDefinition.START_ARTIFACT.name,
            resultJson =
                buildJsonObject {
                    put("status", JsonPrimitive("success"))
                    put("artifactId", JsonPrimitive(artifactId))
                    put(
                        "message",
                        JsonPrimitive(
                            "Artifact initialized. artifactId is \"$artifactId\". " +
                                "Call append_blocks with this exact artifactId. " +
                                "On your LAST append_blocks call you MUST set isComplete:true " +
                                "or the document will not be delivered to the user.",
                        ),
                    )
                }.toString(),
        )
    }

    fun buildLibraryItemEntity(
        params: StartArtifactParams,
        messageId: MessageId,
        artifactId: String,
        rawJson: String,
    ): LibraryItemEntity {
        val now = System.currentTimeMillis()
        val plain =
            LibraryItemEntity(
                id = artifactId,
                title = params.title,
                mimeType = LibraryMimeResolver.mimeTypeForArtifactFormat(null),
                segment = "DOCUMENTS",
                createdAt = now,
                modifiedAt = now,
                sourceKind = "DOCGEN",
                messageId = messageId,
                syncStatus = "LOCAL_ONLY",
                documentJson = rawJson,
                author = params.author,
                targetFormat = null,
                pendingSync = 0,
                updatedAt = now,
            )
        return SensitiveEntityFieldEncryptors.encrypt(plain, healer)
    }

    fun validatedInitialDocumentJson(params: StartArtifactParams): Result<String> {
        val initialDocJson =
            buildJsonObject {
                put("version", JsonPrimitive("1.0"))
                put(
                    "metadata",
                    buildJsonObject {
                        put("title", JsonPrimitive(params.title))
                        params.author?.let { put("author", JsonPrimitive(it)) }
                    },
                )
                put("blocks", JsonArray(emptyList()))
            }

        val rawJson = initialDocJson.toString()
        return documentValidation.validate(rawJson).map { rawJson }
    }

    suspend fun appendBlocks(
        params: AppendBlocksParams,
        assistantMessageId: MessageId?,
    ): ToolExecutionResult {
        val entity =
            libraryItemDao.getItemById(params.artifactId)
                ?: return errorResult(
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    message = "Artifact not found: ${params.artifactId}",
                )
        if (entity.sourceKind != "DOCGEN" || entity.documentJson == null) {
            return errorResult(
                toolName = ToolDefinition.APPEND_BLOCKS.name,
                message = "Item is not a mutable docgen artifact: ${params.artifactId}",
            )
        }

        val docId = params.artifactId
        val (currentDoc, currentBlocks) =
            appendedBlocks(entity = entity, params = params, docId = docId)
                ?: return errorResult(
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    message = "Failed to read artifact document: $docId",
                )
        val startIndex = currentBlocks.size - params.blocks.size
        val updatedDoc = updatedDocumentWithBlocks(currentDoc, currentBlocks)

        val mergedJson = updatedDoc.toString()
        documentValidation.validate(mergedJson).onFailure { cause ->
            return embedDelegate.documentSchemaViolationResult(
                toolName = ToolDefinition.APPEND_BLOCKS.name,
                phase = "merged_document_after_append",
                cause = cause,
            )
        }

        val now = System.currentTimeMillis()
        val encryptedJson =
            LibraryLegacyAadRegistry.encryptField(
                healer = healer,
                binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "documentJson", docId),
                value = mergedJson,
            ) ?: mergedJson
        val updatedEntity =
            entity.copy(
                messageId = assistantMessageId ?: entity.messageId,
                documentJson = encryptedJson,
                modifiedAt = now,
                updatedAt = now,
                pendingSync = if (params.isComplete) 1 else 0,
            )

        libraryItemDao.updateItem(updatedEntity)

        embedDelegate.launchBlockEmbeddings(params = params, startIndex = startIndex)

        return appendSuccessResult(
            params = params,
            entity = entity,
            docId = docId,
            updatedDoc = updatedDoc,
            totalBlocks = currentBlocks.size,
        )
    }

    fun appendedBlocks(
        entity: LibraryItemEntity,
        params: AppendBlocksParams,
        docId: String,
    ): Pair<JsonObject, MutableList<JsonElement>>? {
        val rawJson = entity.documentJson ?: return null
        val decryptedJson =
            LibraryLegacyAadRegistry.decryptField(
                healer = healer,
                binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "documentJson", docId),
                value = rawJson,
            ) ?: return null
        val currentDoc = runCatching { json.parseToJsonElement(decryptedJson) as? JsonObject }.getOrNull() ?: return null
        val previousBlocks = currentDoc["blocks"] as? JsonArray ?: return null
        val currentBlocks = previousBlocks.toMutableList()
        currentBlocks.addAll(params.blocks)
        return currentDoc to currentBlocks
    }

    private fun errorResult(
        toolName: String,
        message: String,
    ): ToolExecutionResult =
        ToolExecutionResult(
            toolName = toolName,
            resultJson =
                buildJsonObject {
                    put("status", JsonPrimitive("error"))
                    put("message", JsonPrimitive(message))
                }.toString(),
        )

    fun updatedDocumentWithBlocks(
        currentDoc: JsonObject,
        currentBlocks: List<JsonElement>,
    ): JsonObject =
        buildJsonObject {
            currentDoc.forEach { (key, value) ->
                if (key == "blocks") {
                    put("blocks", JsonArray(currentBlocks))
                } else {
                    put(key, value)
                }
            }
        }

    fun appendSuccessResult(
        params: AppendBlocksParams,
        entity: LibraryItemEntity,
        docId: String,
        updatedDoc: JsonObject,
        totalBlocks: Int,
    ): ToolExecutionResult {
        val message = appendCompletionMessage(params = params, totalBlocks = totalBlocks)
        return ToolExecutionResult(
            toolName = ToolDefinition.APPEND_BLOCKS.name,
            resultJson =
                buildJsonObject {
                    put("status", JsonPrimitive("success"))
                    put("totalBlocks", JsonPrimitive(totalBlocks))
                    put("isComplete", JsonPrimitive(params.isComplete))
                    put("message", JsonPrimitive(message))
                    if (params.isComplete) {
                        put("fullDocument", updatedDoc)
                        val title =
                            LibraryLegacyAadRegistry.decryptField(
                                healer = healer,
                                binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "title", docId),
                                value = entity.title,
                            ) ?: ""
                        put("title", JsonPrimitive(title))
                    }
                }.toString(),
        )
    }

    fun appendCompletionMessage(
        params: AppendBlocksParams,
        totalBlocks: Int,
    ): String =
        if (params.isComplete) {
            "Document complete. Total blocks: $totalBlocks. PDF/Word export is now available."
        } else {
            "Appended ${params.blocks.size} blocks. Total so far: $totalBlocks. " +
                "Continue appending remaining sections. " +
                "When the document is fully written, include the final blocks AND set isComplete:true " +
                "in the same call — do not make a separate empty-blocks finalization call."
        }
}
