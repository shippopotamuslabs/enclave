package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.domain.util.ExtractUrlProvenance

/** In-memory [AllowedExtractUrlStorePort] fake preserving real URL provenance normalization. */
class FakeAllowedExtractUrlStore : AllowedExtractUrlStorePort {
    private val buckets = mutableMapOf<String, MutableSet<String>>()

    override fun registerUrls(
        chatId: ChatId?,
        urls: Collection<String>,
    ) {
        val key = chatId?.value ?: EPHEMERAL_SCOPE
        val bucket = buckets.getOrPut(key) { mutableSetOf() }
        urls.mapNotNull(ExtractUrlProvenance::normalizeUrl).forEach { bucket += it }
    }

    override fun registerUrlsFromText(
        chatId: ChatId?,
        text: String,
    ) {
        registerUrls(chatId, ExtractUrlProvenance.extractHttpUrls(text))
    }

    override fun isAllowed(
        chatId: ChatId?,
        url: String,
    ): Boolean {
        val normalized = ExtractUrlProvenance.normalizeUrl(url) ?: return false
        val key = chatId?.value ?: EPHEMERAL_SCOPE
        if (buckets[key]?.contains(normalized) == true) return true
        return chatId != null && buckets[EPHEMERAL_SCOPE]?.contains(normalized) == true
    }

    override fun clearChat(chatId: ChatId?) {
        buckets.remove(chatId?.value ?: EPHEMERAL_SCOPE)
    }

    private companion object {
        private const val EPHEMERAL_SCOPE = "__ephemeral__"
    }
}
