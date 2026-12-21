package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.util.ParseOutcome
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import javax.inject.Inject

/**
 * Application boundary for web-search tool-result parsing (ENC-788 slice 4):
 * feature delegates call this use case instead of invoking the domain
 * wire-format parser directly, so JSON tool-result decoding stays behind
 * the application layer. Behavior is exactly [WebSearchResultParser.parse].
 */
open class ParseWebSearchResultUseCase
    @Inject
    constructor() {
        open fun execute(
            messageId: MessageId,
            resultJson: String,
        ): ParseOutcome<List<WebSearchSource>> = WebSearchResultParser.parse(messageId, resultJson)
    }
