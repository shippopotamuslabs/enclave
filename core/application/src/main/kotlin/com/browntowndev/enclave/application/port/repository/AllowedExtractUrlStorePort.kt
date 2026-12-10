package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.chat.ChatId

/**
 * Stores URLs whose provenance in a chat session is either explicit user input
 * or prior `web_search` tool results, preventing LLM-fabricated exfiltration URLs in `web_extract`.
 */
interface AllowedExtractUrlStorePort {
    fun registerUrls(
        chatId: ChatId?,
        urls: Collection<String>,
    )

    fun registerUrlsFromText(
        chatId: ChatId?,
        text: String,
    )

    fun isAllowed(
        chatId: ChatId?,
        url: String,
    ): Boolean

    fun clearChat(chatId: ChatId?)
}

/** Fail-closed default used when an explicit DI binding is absent in unit tests. */
object DenyAllowedExtractUrlStorePort : AllowedExtractUrlStorePort {
    override fun registerUrls(
        chatId: ChatId?,
        urls: Collection<String>,
    ) = Unit

    override fun registerUrlsFromText(
        chatId: ChatId?,
        text: String,
    ) = Unit

    override fun isAllowed(
        chatId: ChatId?,
        url: String,
    ): Boolean = false

    override fun clearChat(chatId: ChatId?) = Unit
}
