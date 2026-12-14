package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.domain.model.inference.ManageMemoriesParams
import com.browntowndev.enclave.domain.model.inference.MemoryAction
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class ManageMemoriesResult(
    val status: String,
    val id: String? = null,
    val message: String? = null,
)

@Serializable
private data class MemoryResult(
    val id: String,
    val category: String,
    val content: String,
)

@Serializable
private data class ManageMemoriesSearchResult(
    val status: String,
    val memories: List<MemoryResult>,
)

@Singleton
open class ManageMemoriesToolExecutor
    @Inject
    constructor(
        private val memoriesRepository: MemoriesPort,
        private val embeddingEnginePort: EmbeddingEnginePort,
    ) : ToolExecutorPort {
        open override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            require(request.toolName == ToolDefinition.MANAGE_MEMORIES.name) { "Unsupported tool" }

            val params = ToolArgumentsCodec.decode(request) as ManageMemoriesParams
            val action = params.action
            val content = params.content ?: ""
            val categoryStr = params.category ?: "FACTS"
            val id = params.id ?: ""

            var resultJson = "{}"
            try {
                when (action) {
                    MemoryAction.save -> {
                        val cat =
                            try {
                                MemoryCategory.valueOf(categoryStr.uppercase())
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                MemoryCategory.FACTS
                            }
                        val mem = memoriesRepository.insertMemory(cat, content)
                        resultJson = Json.encodeToString(ManageMemoriesResult(status = "success", id = mem.id))
                    }
                    MemoryAction.update -> {
                        memoriesRepository.updateMemory(id, content)
                        resultJson = Json.encodeToString(ManageMemoriesResult(status = "success"))
                    }
                    MemoryAction.delete -> {
                        memoriesRepository.deleteMemory(id)
                        resultJson = Json.encodeToString(ManageMemoriesResult(status = "success"))
                    }
                    MemoryAction.search -> {
                        val queryVector = embeddingEnginePort.getEmbedding(content)
                        val memories = memoriesRepository.searchMemories(queryVector)
                        resultJson =
                            Json.encodeToString(
                                ManageMemoriesSearchResult(
                                    status = "success",
                                    memories =
                                        memories.map {
                                            MemoryResult(
                                                id = it.id,
                                                category = it.category.name,
                                                content = it.content,
                                            )
                                        },
                                ),
                            )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resultJson = Json.encodeToString(ManageMemoriesResult(status = "error", message = e.message))
            }

            return ToolExecutionResult(toolName = request.toolName, resultJson = resultJson)
        }
    }
