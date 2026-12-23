package com.browntowndev.enclave.core.infrastructure.data.profile

import com.browntowndev.enclave.application.port.profile.ProfileExportIngestionPort
import com.browntowndev.enclave.application.port.profile.ProfileExportStoragePort
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusMessageEntity
import com.browntowndev.enclave.core.infrastructure.data.profile.parse.GenericFallbackParser
import com.browntowndev.enclave.core.infrastructure.data.profile.parse.ProviderExportDetector
import com.browntowndev.enclave.domain.model.profile.ConversationRecord
import com.browntowndev.enclave.domain.model.profile.ParseHealthReport
import com.browntowndev.enclave.domain.util.JTokkitTokenCounter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStreamReader
import java.io.Reader
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

private const val SEED_TEXT_PREVIEW_CHARS = 300

@Singleton
class ProfileExportIngestionService
    // ENC-943 (LongParameterList, 9 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val storage: ProfileExportStoragePort,
        private val dao: ProfileCorpusDao,
        private val findingsDao: com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao,
        private val runDao: com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunDao,
        private val openAiParser: com.browntowndev.enclave.core.infrastructure.data.profile.parse.OpenAiExportParser,
        private val anthropicParser: com.browntowndev.enclave.core.infrastructure.data.profile.parse.AnthropicExportParser,
        private val googleParser: com.browntowndev.enclave.core.infrastructure.data.profile.parse.GoogleExportParser,
        private val xaiParser: com.browntowndev.enclave.core.infrastructure.data.profile.parse.XaiExportParser,
        private val fallbackParser: GenericFallbackParser,
    ) : ProfileExportIngestionPort {
        private val detector by lazy {
            ProviderExportDetector(
                parsers = listOf(openAiParser, anthropicParser, googleParser, xaiParser),
                fallback = fallbackParser,
            )
        }

        override suspend fun ingestZipFiles(
            uris: List<String>,
            corpusRunId: String,
        ): List<ParseHealthReport> =
            withContext(Dispatchers.IO) {
                val reports = mutableListOf<ParseHealthReport>()
                for (uri in uris) {
                    reports.addAll(ingestSingleZip(uri, corpusRunId))
                }
                reports
            }

        override suspend fun clearCorpus(corpusRunId: String) {
            dao.deleteMessagesForRun(corpusRunId)
            dao.deleteConversationsForRun(corpusRunId)
            withContext(Dispatchers.IO) {
                tempDirForRun(corpusRunId).deleteRecursively()
            }
        }

        override suspend fun clearAll(corpusRunId: String) {
            clearCorpus(corpusRunId)
            findingsDao.deleteAll(corpusRunId)
            runDao.delete(corpusRunId)
        }

        private suspend fun ingestSingleZip(
            uri: String,
            corpusRunId: String,
        ): List<ParseHealthReport> {
            val reports = mutableListOf<ParseHealthReport>()
            val stream = storage.openInputStream(uri) ?: return reports

            ZipInputStream(stream.buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    processZipEntry(zip = zip, entry = entry, corpusRunId = corpusRunId, reports = reports)
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            return reports
        }

        private suspend fun processZipEntry(
            zip: ZipInputStream,
            entry: ZipEntry,
            corpusRunId: String,
            reports: MutableList<ParseHealthReport>,
        ) {
            if (entry.isDirectory) return
            val entryName = entry.name.substringAfterLast('/')
            val entryReader = InputStreamReader(zip, Charsets.UTF_8)
            val preview = readPreview(entryReader)
            val parser = detector.detect(entryName, preview) ?: return
            val fullReader = PrependedReader(preview, entryReader)
            val (records, report) = parser.parseReader(entryName, fullReader)
            persistRecords(records, corpusRunId)
            reports.add(report)
        }

        private fun readPreview(reader: Reader): String {
            val buf = CharArray(ProviderExportDetector.PREVIEW_CHARS)
            var total = 0
            while (total < buf.size) {
                val read = reader.read(buf, total, buf.size - total)
                if (read == -1) break
                total += read
            }
            return String(buf, 0, total)
        }

        /**
         * Replays [prefix] chars then delegates to [rest]. Does not close [rest] — the caller
         * (ZipInputStream use-block) owns the underlying stream lifecycle.
         */
        private class PrependedReader(
            private val prefix: String,
            private val rest: Reader,
        ) : Reader() {
            private var pos = 0

            override fun read(
                cbuf: CharArray,
                off: Int,
                len: Int,
            ): Int {
                if (pos < prefix.length) {
                    val toCopy = minOf(len, prefix.length - pos)
                    prefix.toCharArray(cbuf, off, pos, pos + toCopy)
                    pos += toCopy
                    return toCopy
                }
                return rest.read(cbuf, off, len)
            }

            override fun close() = Unit
        }

        private suspend fun persistRecords(
            records: List<ConversationRecord>,
            corpusRunId: String,
        ) {
            for (record in records) {
                val conversationId =
                    java.util.UUID
                        .randomUUID()
                        .toString()
                val userText = record.userMessages.joinToString(" ") { it.content }
                val assistantText = record.assistantMessages.joinToString(" ") { it.content }
                val userTokens = JTokkitTokenCounter.countTokens(userText)
                val assistantTokens = JTokkitTokenCounter.countTokens(assistantText)

                val seedText =
                    buildString {
                        append(record.title)
                        record.userMessages.firstOrNull()?.let { append(" ").append(it.content.take(SEED_TEXT_PREVIEW_CHARS)) }
                    }

                val conversationEntity =
                    ProfileCorpusConversationEntity(
                        id = conversationId,
                        corpusRunId = corpusRunId,
                        externalId = record.externalId,
                        title = record.title,
                        provider = record.provider.name,
                        createdAtMs = record.createdAtMs,
                        userTokenCount = userTokens,
                        assistantTokenCount = assistantTokens,
                        messageCount = record.messages.size,
                        userMessageCount = record.userMessages.size,
                        embeddingSeedText = seedText,
                    )
                dao.insertConversation(conversationEntity)

                val messageEntities =
                    record.messages.map { msg ->
                        ProfileCorpusMessageEntity(
                            conversationId = conversationId,
                            corpusRunId = corpusRunId,
                            role = msg.role.name,
                            content = msg.content,
                            createdAtMs = msg.createdAtMs,
                            orderIndex = msg.orderIndex,
                        )
                    }
                dao.insertMessages(messageEntities)
            }
        }

        private fun tempDirForRun(corpusRunId: String): File = File(storage.cacheDir(), "profile_corpus_$corpusRunId")
    }
