package com.browntowndev.enclave.core.infrastructure.data.cac

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Shared CAC file-diff wire shape used by working-diff and pull-request payloads. */
@Serializable
internal data class CacDiffFileDto(
    val path: String,
    @SerialName("old_path") val oldPath: String? = null,
    val status: String,
    val additions: Int = 0,
    val deletions: Int = 0,
    val binary: Boolean = false,
    val diff: String = "",
    val truncated: Boolean = false,
)
