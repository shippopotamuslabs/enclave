package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

@Serializable
internal data class CacWorkingDiffDto(
    @SerialName("session_id") val sessionId: String,
    @SerialName("base_ref") val baseRef: String,
    @SerialName("base_sha") val baseSha: String,
    @SerialName("head_sha") val headSha: String,
    val clean: Boolean,
    val truncated: Boolean,
    @SerialName("file_max_bytes") val fileMaxBytes: Int,
    @SerialName("total_max_bytes") val totalMaxBytes: Int,
    val files: List<CacDiffFileDto>,
) {
    fun toDomain(expectedSessionId: String): CacWorkingDiff {
        if (sessionId != expectedSessionId) throw SerializationException("session_id mismatch")
        val mapped = files.map { it.toWorkingDiffFile() }.sortedBy { it.path }
        if (clean != mapped.isEmpty()) throw SerializationException("clean mismatch")
        return CacWorkingDiff(
            sessionId = sessionId,
            baseRef = baseRef,
            baseSha = baseSha,
            headSha = headSha,
            truncated = truncated,
            fileMaxBytes = fileMaxBytes,
            totalMaxBytes = totalMaxBytes,
            files = mapped,
        )
    }
}

internal fun CacDiffFileDto.toWorkingDiffFile(): CacWorkingDiffFile =
    CacWorkingDiffFile(
        path = path,
        oldPath = oldPath,
        status = status.toWorkingDiffFileStatus(),
        additions = additions,
        deletions = deletions,
        binary = binary,
        unifiedDiff = diff,
        hunks = parseUnifiedDiff(diff),
        truncated = truncated,
    )

private fun String.toWorkingDiffFileStatus(): CacWorkingDiffFileStatus =
    when (this) {
        "added" -> CacWorkingDiffFileStatus.ADDED
        "deleted" -> CacWorkingDiffFileStatus.DELETED
        "modified" -> CacWorkingDiffFileStatus.MODIFIED
        else -> throw SerializationException("unknown status")
    }

@Serializable
internal data class CacDashboardErrorDto(
    val error: String? = null,
)

internal fun parseWorkingDiff(
    body: String,
    expectedSessionId: String,
): CacWorkingDiff = cacMcpJson.decodeFromString<CacWorkingDiffDto>(body).toDomain(expectedSessionId)

internal fun parseErrorMessage(body: String): String? =
    try {
        cacMcpJson.decodeFromString<CacDashboardErrorDto>(body).error
    } catch (_: SerializationException) {
        null
    }
