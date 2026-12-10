package com.browntowndev.enclave.core.infrastructure.inference

internal class ApiClientCache<T : Any>(
    private val onEvicted: (T) -> Unit = {},
) {
    private val clients = LinkedHashMap<String, T>(MAX_CLIENTS, LOAD_FACTOR, true)

    @Synchronized
    fun getOrCreate(
        key: String,
        create: () -> T,
    ): T {
        clients[key]?.let { return it }

        val client = create()
        clients[key] = client
        if (clients.size > MAX_CLIENTS) {
            val oldest = clients.entries.iterator()
            val evicted = oldest.next().value
            oldest.remove()
            onEvicted(evicted)
        }
        return client
    }

    private companion object {
        const val MAX_CLIENTS = 8
        const val LOAD_FACTOR = 0.75f
    }
}
