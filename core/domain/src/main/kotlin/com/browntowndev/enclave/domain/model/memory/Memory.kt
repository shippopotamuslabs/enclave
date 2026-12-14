package com.browntowndev.enclave.domain.model.memory

import java.util.UUID

enum class MemoryCategory {
    CORE_IDENTITY,
    PREFERENCES,
    FACTS,
    PROJECT_CONTEXT,
    PSYCH_PROFILE,
}

data class Memory(
    val id: String = UUID.randomUUID().toString(),
    val category: MemoryCategory,
    val content: String,
    // Timestamps are supplied by the caller from its injected Clock
    // (ENC-776): domain code must not read the system clock directly.
    val createdAt: Long,
    val updatedAt: Long,
)
