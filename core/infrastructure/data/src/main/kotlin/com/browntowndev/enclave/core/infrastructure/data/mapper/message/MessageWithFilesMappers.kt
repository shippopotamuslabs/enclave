package com.browntowndev.enclave.core.infrastructure.data.mapper.message

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceEntity
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageWithFiles
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment

fun MessageWithFiles.toDomain(
    webSearchSources: List<WebSearchSourceEntity> = emptyList(),
    documents: List<LibraryItemEntity> = emptyList(),
    transcriptSegments: List<MessageTranscriptSegment> = emptyList(),
    displayUpdatedAt: Long? = null,
): Message =
    message.toDomain(
        webSearchSources = webSearchSources,
        files = files,
        documents = documents,
        transcriptSegments = transcriptSegments,
        displayUpdatedAt = displayUpdatedAt,
    )
