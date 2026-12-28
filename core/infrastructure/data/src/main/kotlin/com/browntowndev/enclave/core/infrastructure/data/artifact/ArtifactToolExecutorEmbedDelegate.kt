package com.browntowndev.enclave.core.infrastructure.data.artifact
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingEntity
import com.browntowndev.enclave.domain.model.inference.AppendBlocksParams
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.util.ArtifactBlockUtil
import com.browntowndev.enclave.domain.util.sha256Hex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal val json =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

internal class ArtifactToolExecutorEmbedDelegate(
    private val artifactBlockEmbeddingDao: ArtifactBlockEmbeddingDao,
    private val embeddingDao: EmbeddingDao,
    private val embeddingEngine: EmbeddingEnginePort,
    private val externalScope: CoroutineScope,
) {
    fun launchBlockEmbeddings(
        params: AppendBlocksParams,
        startIndex: Int,
    ) {
        // Real-time embedding (fire and forget on external scope)
        externalScope.launch {
            embedAppendedBlocks(params = params, startIndex = startIndex)
        }
    }

    suspend fun embedAppendedBlocks(
        params: AppendBlocksParams,
        startIndex: Int,
    ) {
        params.blocks.forEachIndexed { index, blockElement ->
            val blockText = ArtifactBlockUtil.getVisibleText(blockElement)
            if (blockText.isBlank()) return@forEachIndexed

            val blockIndex = startIndex + index
            val compositeId = "${params.artifactId}_$blockIndex"
            embedBlockText(blockText = blockText, compositeId = compositeId)
        }
    }

    suspend fun embedBlockText(
        blockText: String,
        compositeId: String,
    ) {
        val hash = blockText.sha256Hex()
        try {
            val embedding = embeddingEngine.getEmbedding(blockText)
            val buffer =
                java.nio.ByteBuffer
                    .allocate(embedding.size * 4)
                    .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (f in embedding) buffer.putFloat(f)
            val vectorBlob = buffer.array()

            artifactBlockEmbeddingDao.deleteBlockEmbedding(
                androidx.sqlite.db.SimpleSQLiteQuery(
                    "DELETE FROM artifact_block_embeddings WHERE id = ?",
                    arrayOf(compositeId),
                ),
            )
            artifactBlockEmbeddingDao.insertBlockEmbedding(
                androidx.sqlite.db.SimpleSQLiteQuery(
                    "INSERT INTO artifact_block_embeddings(id, vector) VALUES (?, ?)",
                    arrayOf(compositeId, vectorBlob),
                ),
            )
            embeddingDao.insertEmbeddingMetadata(EmbeddingEntity(compositeId, hash))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort: don't fail tool execution on embedding persistence failure.
        }
    }

    fun toolArgumentsViolationResult(
        toolName: String,
        phase: String,
        cause: Throwable,
    ): ToolExecutionResult {
        val details = cause.message ?: cause.toString()
        val payload =
            buildJsonObject {
                put("status", JsonPrimitive("error"))
                put("code", JsonPrimitive("TOOL_ARGUMENTS_VIOLATION"))
                put("phase", JsonPrimitive(phase))
                put(
                    "message",
                    JsonPrimitive(
                        "Tool arguments failed Rust-backed validation. Fix the JSON and try again.",
                    ),
                )
                put("validationDetails", JsonPrimitive(details))
                put(
                    "schemaHint",
                    JsonPrimitive(
                        "start_artifact: {\"title\":\"string\",\"author?\":\"string\"} (camelCase). " +
                            "append_blocks: {\"artifactId\":\"uuid-from-start_artifact\",\"blocks\":[block...]," +
                            "\"isComplete\":boolean}. " +
                            "Each block needs \"type\": heading|paragraph|list|table|code|math|image|page_break " +
                            "with the required fields for that variant.",
                    ),
                )
            }
        return ToolExecutionResult(toolName = toolName, resultJson = payload.toString())
    }

    fun documentSchemaViolationResult(
        toolName: String,
        phase: String,
        cause: Throwable,
    ): ToolExecutionResult {
        val details = cause.message ?: cause.toString()
        val payload =
            buildJsonObject {
                put("status", JsonPrimitive("error"))
                put("code", JsonPrimitive("DOCUMENT_SCHEMA_VIOLATION"))
                put("phase", JsonPrimitive(phase))
                put(
                    "message",
                    JsonPrimitive(
                        "The document JSON failed Rust-backed schema validation (Enclave Document schema). " +
                            "Fix the blocks in this tool call and try again.",
                    ),
                )
                put("validationDetails", JsonPrimitive(details))
                put(
                    "schemaHint",
                    JsonPrimitive(
                        "Each block is a tagged union: include \"type\" as one of heading, paragraph, list, " +
                            "table, code, math, image, page_break, with the required fields for that variant " +
                            "(e.g. heading requires integer \"level\" and string \"text\"). " +
                            "The authoritative schema is exported from the same docgen library used for validation.",
                    ),
                )
            }
        return ToolExecutionResult(toolName = toolName, resultJson = payload.toString())
    }
}
