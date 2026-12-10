package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.domain.util.ExtractUrlProvenance
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thread-safe, per-chat bounded store of normalized HTTP(S) URLs originating from explicit user input
 * or prior `web_search` results.
 */
@Singleton
class AllowedExtractUrlStore
    @Inject
    constructor() : AllowedExtractUrlStorePort {
        private val lock = Any()
        private val urlsByChat =
            object : LinkedHashMap<String, LinkedHashSet<String>>(MAX_CHATS, LOAD_FACTOR, true) {
                override fun removeEldestEntry(
                    eldest: MutableMap.MutableEntry<String, LinkedHashSet<String>>?,
                ): Boolean = size > MAX_CHATS
            }

        override fun registerUrls(
            chatId: ChatId?,
            urls: Collection<String>,
        ) {
            if (urls.isEmpty()) return
            val normalizedUrls = urls.mapNotNull(ExtractUrlProvenance::normalizeUrl)
            if (normalizedUrls.isEmpty()) return

            val key = scopeKey(chatId)
            synchronized(lock) {
                val bucket = urlsByChat.getOrPut(key) { LinkedHashSet() }
                for (normalized in normalizedUrls) {
                    if (normalized !in bucket && bucket.size >= MAX_URLS_PER_CHAT) {
                        val iterator = bucket.iterator()
                        if (iterator.hasNext()) {
                            iterator.next()
                            iterator.remove()
                        }
                    }
                    bucket.add(normalized)
                }
            }
        }

        override fun registerUrlsFromText(
            chatId: ChatId?,
            text: String,
        ) {
            val extracted = ExtractUrlProvenance.extractHttpUrls(text)
            registerUrls(chatId, extracted)
        }

        override fun isAllowed(
            chatId: ChatId?,
            url: String,
        ): Boolean {
            val normalized = ExtractUrlProvenance.normalizeUrl(url) ?: return false
            synchronized(lock) {
                if (urlsByChat[scopeKey(chatId)]?.contains(normalized) == true) return true
                if (chatId != null && urlsByChat[EPHEMERAL_SCOPE_KEY]?.contains(normalized) == true) return true
                return false
            }
        }

        override fun clearChat(chatId: ChatId?) {
            synchronized(lock) {
                urlsByChat.remove(scopeKey(chatId))
            }
        }

        private fun scopeKey(chatId: ChatId?): String = chatId?.value ?: EPHEMERAL_SCOPE_KEY

        companion object {
            private const val EPHEMERAL_SCOPE_KEY = "__ephemeral__"
            private const val MAX_CHATS = 32
            private const val MAX_URLS_PER_CHAT = 256
            private const val LOAD_FACTOR = 0.75f
        }
    }
