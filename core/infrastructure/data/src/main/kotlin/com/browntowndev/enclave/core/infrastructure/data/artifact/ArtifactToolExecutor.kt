package com.browntowndev.enclave.core.infrastructure.data.artifact
import com.browntowndev.enclave.application.port.docgen.DocumentValidationPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.domain.model.inference.AppendBlocksParams
import com.browntowndev.enclave.domain.model.inference.StartArtifactParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import kotlinx.coroutines.CoroutineScope
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class ArtifactToolExecutor
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val libraryItemDao: LibraryItemDao,
        private val artifactBlockEmbeddingDao: ArtifactBlockEmbeddingDao,
        private val embeddingDao: EmbeddingDao,
        private val embeddingEngine: EmbeddingEnginePort,
        private val documentValidation: DocumentValidationPort,
        private val healer: SensitivePersistenceSelfHealer,
        @ApplicationScope private val externalScope: CoroutineScope,
        private val newArtifactDocumentId: () -> String = { UUID.randomUUID().toString() },
    ) : ToolExecutorPort {
        private val embedDelegate =
            ArtifactToolExecutorEmbedDelegate(
                artifactBlockEmbeddingDao = artifactBlockEmbeddingDao,
                embeddingDao = embeddingDao,
                embeddingEngine = embeddingEngine,
                externalScope = externalScope,
            )
        private val delegate =
            ArtifactToolExecutorDelegate(
                libraryItemDao = libraryItemDao,
                documentValidation = documentValidation,
                healer = healer,
                newArtifactDocumentId = newArtifactDocumentId,
                embedDelegate = embedDelegate,
            )

        open override suspend fun execute(request: ToolCallRequest): ToolExecutionResult =
            when (request.toolName) {
                ToolDefinition.START_ARTIFACT.name -> {
                    documentValidation.validateStartArtifactArgs(request.argumentsJson).onFailure { cause ->
                        return embedDelegate.toolArgumentsViolationResult(
                            toolName = ToolDefinition.START_ARTIFACT.name,
                            phase = "start_artifact_arguments",
                            cause = cause,
                        )
                    }
                    val params = ToolArgumentsCodec.decode(request) as StartArtifactParams
                    delegate.startArtifact(params, request.assistantMessageId)
                }
                ToolDefinition.APPEND_BLOCKS.name -> {
                    documentValidation.validateAppendBlocksArgs(request.argumentsJson).onFailure { cause ->
                        return embedDelegate.toolArgumentsViolationResult(
                            toolName = ToolDefinition.APPEND_BLOCKS.name,
                            phase = "append_blocks_arguments",
                            cause = cause,
                        )
                    }
                    val params = ToolArgumentsCodec.decode(request) as AppendBlocksParams
                    delegate.appendBlocks(params, request.assistantMessageId)
                }
                else -> throw IllegalArgumentException("Unsupported tool: ${request.toolName}")
            }
    }
