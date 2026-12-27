package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.FirestoreSyncPlaceholderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChatSyncDaos
    // ENC-943 (LongParameterList, 11 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        val chatDao: ChatDao,
        val messageDao: MessageDao,
        val chatSummaryDao: ChatSummaryDao,
        val messageFileDao: MessageFileDao,
        val messageVisionAnalysisDao: MessageVisionAnalysisDao,
        val messageTranscriptSegmentDao: MessageTranscriptSegmentDao,
        val messageInferenceTelemetryDao: MessageInferenceTelemetryDao,
        val webSearchSourceDao: WebSearchSourceDao,
        val libraryItemDao: LibraryItemDao,
        val libraryItemMutationDao: LibraryItemMutationDao,
        val libraryItemSyncDao: LibraryItemSyncDao,
        val embeddingDao: EmbeddingDao,
        val firestoreSyncPlaceholderDao: FirestoreSyncPlaceholderDao,
    )
