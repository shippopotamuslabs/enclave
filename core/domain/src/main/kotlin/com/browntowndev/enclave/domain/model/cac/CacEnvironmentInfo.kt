package com.browntowndev.enclave.domain.model.cac

import java.util.Locale

/** Folded environment status as reported by the daemon's `env.list`. */
enum class CacEnvironmentStatus {
    DRAFT,
    PENDING_APPROVAL,
    APPROVED,
    PUBLISHING,
    PUBLISHED,
    UNKNOWN,
    ;

    companion object {
        fun fromWire(raw: String?): CacEnvironmentStatus =
            when (raw?.trim()?.lowercase(Locale.ROOT)) {
                "draft" -> DRAFT
                "pending_approval" -> PENDING_APPROVAL
                "approved" -> APPROVED
                "publishing" -> PUBLISHING
                "published" -> PUBLISHED
                else -> UNKNOWN
            }
    }
}

/**
 * Projection of the daemon's folded environment state: only the fields the
 * connection test and environment picker consume. Script bodies, revisions,
 * and publish metadata stay in the daemon. [repoSlug] is the GitHub repo
 * bound at creation (ENC-1013), blank when none is bound; [checkpointRef]
 * is the published checkpoint when one exists (ENC-1130).
 */
data class CacEnvironmentInfo(
    val name: String,
    val status: CacEnvironmentStatus,
    val version: Int = 0,
    val repoSlug: String = "",
    val checkpointRef: String? = null,
)
