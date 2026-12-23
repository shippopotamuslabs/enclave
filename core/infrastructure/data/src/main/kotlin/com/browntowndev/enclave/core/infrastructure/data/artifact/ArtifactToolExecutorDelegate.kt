package com.browntowndev.enclave.core.infrastructure.data.artifact
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentDao
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentEntity
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.AppendBlocksParams
import com.browntowndev.enclave.domain.model.inference.StartArtifactParams
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.application.port.docgen.DocumentValidationPort
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal class ArtifactToolExecutorDelegate(
    private val documentDao: DocumentDao,
    private val documentValidation: DocumentValidationPort,
    private val localEncryption: LocalDataEncryptionService,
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
            buildDocumentEntity(
                params = params,
                messageId = messageId,
                artifactId = artifactId,
                rawJson = rawJson,
            )

        documentDao.insertDocument(entity)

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

    fun buildDocumentEntity(
        params: StartArtifactParams,
        messageId: MessageId,
        artifactId: String,
        rawJson: String,
    ): DocumentEntity =
        DocumentEntity(
            id = artifactId,
            messageId = messageId,
            title =
                localEncryption.encryptString(
                    params.title,
                    AadContext("DocumentEntity", "title", artifactId).toBytes(),
                ),
            author =
                localEncryption.encryptNullable(
                    params.author,
                    AadContext("DocumentEntity", "author", artifactId).toBytes(),
                ),
            targetFormat = null,
            json =
                localEncryption.encryptString(
                    rawJson,
                    AadContext("DocumentEntity", "json", artifactId).toBytes(),
                ),
            pendingSync = 0,
        )

    fun validatedInitialDocumentJson(params: StartArtifactParams): Result<String> {
        // Initial empty document structure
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
            documentDao.getDocumentById(params.artifactId)
                ?: return ToolExecutionResult(
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    resultJson = """{"status":"error","message":"Artifact not found: ${params.artifactId}"}""",
                )

        val docId = params.artifactId
        val jsonAad = AadContext("DocumentEntity", "json", docId).toBytes()
        val (currentDoc, currentBlocks) = appendedBlocks(entity = entity, params = params, jsonAad = jsonAad)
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

        val updatedEntity =
            entity.copy(
                messageId = assistantMessageId ?: entity.messageId,
                json = localEncryption.encryptString(mergedJson, jsonAad),
                updatedAt = System.currentTimeMillis(),
                pendingSync = if (params.isComplete) 1 else 0,
            )

        documentDao.updateDocument(updatedEntity)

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
        entity: DocumentEntity,
        params: AppendBlocksParams,
        jsonAad: ByteArray,
    ): Pair<JsonObject, MutableList<kotlinx.serialization.json.JsonElement>> {
        val currentDoc: JsonObject =
            json.parseToJsonElement(localEncryption.decryptString(entity.json, jsonAad)) as JsonObject
        val previousBlocks = (currentDoc["blocks"] as JsonArray)
        val currentBlocks = previousBlocks.toMutableList()
        currentBlocks.addAll(params.blocks)
        return currentDoc to currentBlocks
    }

    fun updatedDocumentWithBlocks(
        currentDoc: JsonObject,
        currentBlocks: List<kotlinx.serialization.json.JsonElement>,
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
        entity: DocumentEntity,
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
                        put(
                            "title",
                            JsonPrimitive(
                                localEncryption.decryptString(
                                    entity.title,
                                    AadContext("DocumentEntity", "title", docId).toBytes(),
                                ),
                            ),
                        )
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
