package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.cloud.CloudDocumentExtractorPort
import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.Locale
import javax.inject.Inject

/** One ranked Library search hit (ENC-1093): the item plus its match [score]. */
data class LibrarySearchCandidate(
    val item: LibraryItem,
    val score: Double,
)

/**
 * Ranked search outcome. [ambiguous] is true when the top two candidates
 * score close together; the model-facing guidance then asks the model to
 * list the candidates for the user instead of attaching one silently.
 */
data class LibrarySearchOutcome(
    val query: String,
    val candidates: List<LibrarySearchCandidate>,
    val ambiguous: Boolean,
) {
    val guidance: String?
        get() =
            if (ambiguous) {
                "Top candidates are close. List the candidate titles for the user and ask which " +
                    "one to attach, or attach none yet."
            } else {
                null
            }
}

/**
 * Searches saved Library documents by title and extracted text (ENC-1093).
 * Title hits outweigh text hits; recency breaks ties. Vague queries return
 * ranked candidates instead of one forced pick.
 */
class SearchLibraryItemsUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        suspend operator fun invoke(
            query: String,
            limit: Int = DEFAULT_LIMIT,
        ): LibrarySearchOutcome {
            val boundedLimit = limit.coerceIn(MIN_LIMIT, MAX_LIMIT)
            val documents = itemPort.observeAllItems().first().filter { it.segment == LibrarySegment.DOCUMENTS }
            val candidates =
                documents
                    .mapNotNull { item -> scoreFor(item, query)?.let { score -> LibrarySearchCandidate(item, score) } }
                    .sortedWith(compareByDescending<LibrarySearchCandidate> { it.score }.thenByDescending { it.item.modifiedAt })
                    .take(boundedLimit)
            return LibrarySearchOutcome(query = query, candidates = candidates, ambiguous = isAmbiguous(candidates))
        }

        private fun isAmbiguous(candidates: List<LibrarySearchCandidate>): Boolean {
            val first = candidates.firstOrNull() ?: return false
            val second = candidates.getOrNull(1) ?: return false
            return second.score > 0.0 && second.score >= first.score * AMBIGUITY_RATIO
        }

        private fun scoreFor(
            item: LibraryItem,
            query: String,
        ): Double? {
            val tokens = tokenize(query)
            if (tokens.isEmpty()) return null
            val titleLower = item.title.lowercase(Locale.ROOT)
            val titleScore = tokens.count { titleLower.contains(it) } * TITLE_TOKEN_WEIGHT
            val fullQueryBonus =
                if (query.trim().length >= FULL_QUERY_MIN_LENGTH && titleLower.contains(query.trim().lowercase(Locale.ROOT))) {
                    FULL_QUERY_TITLE_BONUS
                } else {
                    0.0
                }
            val textScore = textTokenHits(item.extractedText, tokens) * TEXT_TOKEN_WEIGHT
            val total = titleScore + fullQueryBonus + textScore
            return total.takeIf { it > 0.0 }
        }

        private fun textTokenHits(
            extractedText: String?,
            tokens: List<String>,
        ): Int {
            if (extractedText.isNullOrBlank()) return 0
            val textTokens = tokenize(extractedText)
            val counts = textTokens.groupingBy { it }.eachCount()
            return tokens.sumOf { token -> (counts[token] ?: 0).coerceAtMost(MAX_TEXT_HITS_PER_TOKEN) }
        }

        private fun tokenize(text: String): List<String> =
            text
                .lowercase(Locale.ROOT)
                .split(TOKEN_SPLIT)
                .filter { it.length > 1 }

        private companion object {
            const val DEFAULT_LIMIT: Int = 5
            const val MIN_LIMIT: Int = 1
            const val MAX_LIMIT: Int = 20
            const val TITLE_TOKEN_WEIGHT: Double = 3.0
            const val TEXT_TOKEN_WEIGHT: Double = 1.0
            const val FULL_QUERY_TITLE_BONUS: Double = 5.0
            const val FULL_QUERY_MIN_LENGTH: Int = 3
            const val MAX_TEXT_HITS_PER_TOKEN: Int = 5
            const val AMBIGUITY_RATIO: Double = 0.8
            val TOKEN_SPLIT: Regex = Regex("[^a-z0-9]+")
        }
    }

/** Lists saved Library documents most recently updated first (ENC-1093). */
class ListRecentLibraryDocumentsUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        suspend operator fun invoke(limit: Int = DEFAULT_LIMIT): List<LibraryItem> {
            val boundedLimit = limit.coerceIn(MIN_LIMIT, MAX_LIMIT)
            return itemPort
                .observeAllItems()
                .first()
                .filter { it.segment == LibrarySegment.DOCUMENTS }
                .sortedByDescending { it.modifiedAt }
                .take(boundedLimit)
        }

        private companion object {
            const val DEFAULT_LIMIT: Int = 10
            const val MIN_LIMIT: Int = 1
            const val MAX_LIMIT: Int = 50
        }
    }

/** Attach outcome: the attached item and its bounded text for context (ENC-1093). */
data class AttachLibraryDocumentOutcome(
    val item: LibraryItem,
    val text: String,
)

/**
 * Attaches a Library document to the current chat (ENC-1093). Attachment
 * reuses the item's existing provenance link: the item's chat and message
 * become this chat's, so the chat read model renders its card under the
 * attaching message and the link survives across turns with no new table.
 * Text resolution prefers the stored excerpt, then live extraction of the
 * kept file, then stored document JSON; the result is bounded for context.
 */
class AttachLibraryDocumentUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val documentExtractor: CloudDocumentExtractorPort,
    ) {
        suspend operator fun invoke(
            itemId: String,
            chatId: ChatId?,
            messageId: MessageId?,
        ): AttachLibraryDocumentOutcome? {
            val item = itemPort.getItemById(itemId) ?: return null
            val attached = if (chatId != null) attachToChat(item, chatId, messageId) else item
            return AttachLibraryDocumentOutcome(item = attached, text = resolveText(attached))
        }

        private suspend fun attachToChat(
            item: LibraryItem,
            chatId: ChatId,
            messageId: MessageId?,
        ): LibraryItem {
            val provenance = item.provenance.copy(chatId = chatId, messageId = messageId ?: item.provenance.messageId)
            return itemPort.upsertItem(item.copy(provenance = provenance))
        }

        private suspend fun resolveText(item: LibraryItem): String {
            val stored = item.extractedText?.takeIf { it.isNotBlank() }
            val text = stored ?: extractText(item) ?: item.documentJson.orEmpty()
            return text.take(MAX_TEXT_CHARS)
        }

        private suspend fun extractText(item: LibraryItem): String? {
            if (item.localUri.isBlank()) return null
            return try {
                documentExtractor.extractText(item.localUri, item.mimeType).content.takeIf { it.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        private companion object {
            const val MAX_TEXT_CHARS: Int = 8_000
        }
    }

/**
 * The document attached to a chat (ENC-1093): the most recently modified
 * Library document whose provenance chat is [chatId]. Generators consult
 * this to replace the attached item in place; null means no attachment.
 */
class GetAttachedLibraryDocumentUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
    ) {
        suspend operator fun invoke(chatId: ChatId): LibraryItem? =
            itemPort
                .observeAllItems()
                .first()
                .filter { it.segment == LibrarySegment.DOCUMENTS && it.provenance.chatId == chatId }
                .maxByOrNull { it.modifiedAt }
    }

/**
 * Builds the living-document edit context for a chat's attached item
 * (ENC-1093): the item id, its last saved viewer state, and its declared
 * schema. Null when the chat has no attached document. The CAC gate passes
 * the result into the session bind so the session replaces that document.
 */
class BuildLivingDocumentEditContextUseCase
    @Inject
    constructor(
        private val getAttachedLibraryDocument: GetAttachedLibraryDocumentUseCase,
        private val statePort: LibraryItemStatePort,
    ) {
        suspend operator fun invoke(chatId: String): LivingDocumentEditContext? {
            val item = getAttachedLibraryDocument(ChatId(chatId)) ?: return null
            return LivingDocumentEditContext(
                replacesItemId = item.id,
                currentStateJson = statePort.getState(item.id)?.stateJson,
                schemaJson = item.stateSchemaJson,
            )
        }
    }
