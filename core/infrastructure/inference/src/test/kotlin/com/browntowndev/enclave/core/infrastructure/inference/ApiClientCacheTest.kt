package com.browntowndev.enclave.core.infrastructure.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ApiClientCacheTest {
    @Test
    fun `cache hits reuse clients and eviction releases the least recently used one`() {
        val evicted = mutableListOf<Int>()
        val cache = ApiClientCache<Int>(onEvicted = { evicted.add(it) })
        repeat(8) { key ->
            cache.getOrCreate(key.toString()) { key }
        }

        assertEquals(0, cache.getOrCreate("0") { error("Expected cached client") })
        cache.getOrCreate("8") { 8 }
        assertEquals(listOf(1), evicted)
        assertEquals(0, cache.getOrCreate("0") { error("Expected cached client") })
    }
}
