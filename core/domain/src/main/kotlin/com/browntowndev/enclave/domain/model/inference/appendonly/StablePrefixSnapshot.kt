package com.browntowndev.enclave.domain.model.inference.appendonly

data class StablePrefixSnapshot(
    val systemPrompt: String,
    val toolsFingerprint: String,
    val version: Int,
)
