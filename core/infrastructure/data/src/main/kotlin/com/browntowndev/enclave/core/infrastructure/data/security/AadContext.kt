package com.browntowndev.enclave.core.infrastructure.data.security

data class AadContext(
    val owner: String,
    val field: String,
    val entityId: String,
) {
    fun toBytes(): ByteArray = "$owner|$field|$entityId".toByteArray(Charsets.UTF_8)
}
