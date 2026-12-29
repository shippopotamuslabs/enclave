package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.cloud.CloudDocumentExtractorPort
import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.util.Clock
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
 * A zero-hit outcome carries browse-or-ask guidance instead of silence.
 */
data class LibrarySearchOutcome(
    val query: String,
    val candidates: List<LibrarySearchCandidate>,
    val ambiguous: Boolean,
) {
    val guidance: String?
        get() =
            when {
                candidates.isEmpty() -> NO_MATCH_GUIDANCE
                ambiguous -> AMBIGUOUS_GUIDANCE
                else -> null
            }

    private companion object {
        const val AMBIGUOUS_GUIDANCE: String =
            "Top candidates are close. List the candidate titles for the user and ask which " +
                "one to attach, or attach none yet."
        const val NO_MATCH_GUIDANCE: String =
            "No saved documents matched. Call list_library_documents to browse, or ask the user."
    }
}

/**
 * Searches saved Library documents by title and extracted text (ENC-1093).
 * Per query token, one title hit (3.0) outweighs the maximum text hits
 * for that token (2.0: substring token matches capped at 2, weight 1.0);
 * a full-query title substring adds a bonus. Recency breaks ties. Vague
 * queries return ranked candidates instead of one forced pick.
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
            val ranked =
                documents
                    .mapNotNull { item -> scoreFor(item, query)?.let { score -> LibrarySearchCandidate(item, score) } }
                    .sortedWith(compareByDescending<LibrarySearchCandidate> { it.score }.thenByDescending { it.item.modifiedAt })
            return LibrarySearchOutcome(
                query = query,
                candidates = ranked.take(boundedLimit),
                ambiguous = isAmbiguous(ranked),
            )
        }

        private fun isAmbiguous(ranked: List<LibrarySearchCandidate>): Boolean {
            val first = ranked.firstOrNull() ?: return false
            val second = ranked.getOrNull(1) ?: return false
            return second.score > 0.0 && second.score >= first.score * AMBIGUITY_RATIO
        }

        private fun scoreFor(
            item: LibraryItem,
            query: String,
        ): Double? {
            val tokens = tokenize(query).distinct()
            if (tokens.isEmpty()) return null
            val titleLower = item.title.lowercase(Locale.ROOT)
            val titleScore = tokens.count { titleLower.contains(it) } * TITLE_TOKEN_WEIGHT
            val textScore = textTokenHits(item.extractedText, tokens) * TEXT_TOKEN_WEIGHT
            val total = titleScore + fullQueryBonus(query, titleLower) + textScore
            return total.takeIf { it > 0.0 }
        }

        private fun fullQueryBonus(
            query: String,
            titleLower: String,
        ): Double {
            val trimmed = query.trim().lowercase(Locale.ROOT)
            return if (trimmed.length >= FULL_QUERY_MIN_LENGTH && titleLower.contains(trimmed)) {
                FULL_QUERY_TITLE_BONUS
            } else {
                0.0
            }
        }

        private fun textTokenHits(
            extractedText: String?,
            tokens: List<String>,
        ): Int {
            if (extractedText.isNullOrBlank()) return 0
            val textTokens = tokenize(extractedText)
            return tokens.sumOf { token ->
                textTokens.count { it.contains(token) }.coerceAtMost(MAX_TEXT_HITS_PER_TOKEN)
            }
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
            const val MAX_TEXT_HITS_PER_TOKEN: Int = 2
            const val AMBIGUITY_RATIO: Double = 0.8
            val TOKEN_SPLIT: Regex = Regex("[^\\p{L}\\p{N}]+")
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
 * is explicit, separate from provenance origin: a targeted port update
 * sets the provenance chat/message (so the chat read model renders the
 * card under the attaching message, or under no message when the caller
 * supplies none) and stamps `lastOpenedAt` as the attach marker. The
 * marker column is shared with viewer-open (`RecordLibraryItemOpenedUseCase`
 * stamps it too), so a document the user opened counts attached in its
 * provenance chat; an origin-ingested, never-opened item never counts.
 * Text resolution prefers live extraction of the kept file over the
 * stored preview excerpt, then stored document JSON; the result is
 * bounded for context with a truncation marker when cut.
 */
class AttachLibraryDocumentUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val documentExtractor: CloudDocumentExtractorPort,
        private val clock: Clock,
    ) {
        suspend operator fun invoke(
            itemId: String,
            chatId: ChatId?,
            messageId: MessageId?,
        ): AttachLibraryDocumentOutcome? {
            val targetChatId = chatId ?: return null
            val item = itemPort.getItemById(itemId) ?: return null
            if (item.segment != LibrarySegment.DOCUMENTS) return null
            itemPort.recordItemOpened(item.id, clock.currentTimeMillis(), targetChatId, messageId)
            val attached = itemPort.getItemById(item.id) ?: item
            return AttachLibraryDocumentOutcome(item = attached, text = resolveText(attached))
        }

        private suspend fun resolveText(item: LibraryItem): String {
            val stored = item.extractedText?.takeIf { it.isNotBlank() }
            val text = extractText(item) ?: stored ?: item.documentJson.orEmpty()
            return if (text.length > MAX_TEXT_CHARS) text.take(MAX_TEXT_CHARS) + TRUNCATION_MARKER else text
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
            const val TRUNCATION_MARKER: String = "\n[truncated]"
        }
    }

/**
 * The document attached to a chat (ENC-1093): the most recently attached
 * Library document for the chat. Attachment requires provenance chat
 * match plus the `lastOpenedAt` marker stamped by attach (see
 * [AttachLibraryDocumentUseCase]); origin-created items never opened or
 * attached do not count. Generators consult this to replace the attached
 * item in place; null means no attachment.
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
                .filter {
                    it.segment == LibrarySegment.DOCUMENTS &&
                        it.provenance.chatId == chatId &&
                        it.lastOpenedAt != null
                }.maxByOrNull { it.lastOpenedAt ?: Long.MIN_VALUE }
    }

/**
 * Builds the living-document edit context for a chat's attached item
 * (ENC-1093): the item id and title, its last saved viewer state, and
 * its declared schema. Null when the chat has no attached document. The
 * CAC gate passes the result into the session bind so the session
 * replaces that document.
 */
class BuildLivingDocumentEditContextUseCase
    @Inject
    constructor(
        private val getAttachedLibraryDocument: GetAttachedLibraryDocumentUseCase,
        private val statePort: LibraryItemStatePort,
    ) {
        suspend operator fun invoke(chatId: ChatId): LivingDocumentEditContext? {
            val item = getAttachedLibraryDocument(chatId) ?: return null
            return LivingDocumentEditContext(
                replacesItemId = item.id,
                currentStateJson = statePort.getState(item.id)?.stateJson,
                schemaJson = item.stateSchemaJson,
                title = item.title,
            )
        }
    }
