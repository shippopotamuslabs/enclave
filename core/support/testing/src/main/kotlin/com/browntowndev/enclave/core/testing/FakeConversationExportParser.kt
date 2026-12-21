package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.profile.ConversationExportParserPort
import com.browntowndev.enclave.domain.model.profile.ConversationProvider
import com.browntowndev.enclave.domain.model.profile.ConversationRecord
import com.browntowndev.enclave.domain.model.profile.ParseHealthReport

/** Configurable [ConversationExportParserPort] fake (ENC-266). Never throws, matching the port contract. */
class FakeConversationExportParser(
    override val provider: ConversationProvider = ConversationProvider.UNKNOWN,
) : ConversationExportParserPort {
    var canHandleResult: Boolean = false
    var parseResult: Pair<List<ConversationRecord>, ParseHealthReport> =
        emptyList<ConversationRecord>() to
            ParseHealthReport(
                provider = provider,
                totalEntries = 0,
                extractedConversations = 0,
                totalMessages = 0,
                messagesWithText = 0,
                skippedMalformed = 0,
            )
    val parseCalls = mutableListOf<String>()

    override fun canHandle(
        entryName: String,
        contentPreview: String,
    ): Boolean = canHandleResult

    override fun parse(
        entryName: String,
        content: String,
    ): Pair<List<ConversationRecord>, ParseHealthReport> {
        parseCalls += entryName
        return parseResult
    }
}
