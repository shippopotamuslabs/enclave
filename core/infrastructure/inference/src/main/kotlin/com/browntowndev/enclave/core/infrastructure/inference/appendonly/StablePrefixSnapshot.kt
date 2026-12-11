package com.browntowndev.enclave.core.infrastructure.inference.appendonly

internal data class StablePrefixSnapshot(
    val systemPrompt: String,
    val toolsFingerprint: String,
    val version: Int,
)
