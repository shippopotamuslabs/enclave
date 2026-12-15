package com.browntowndev.enclave.domain.model.download

enum class PackPresenceState {
    INSTALLED,
    ZIP_READY_TO_INSTALL,
    NEEDS_DOWNLOAD,
}

data class ModelPackMemberStatus(
    val role: ModelPackRole,
    val fileName: String,
    val isVerifiedOnDisk: Boolean,
    val isSourceZipPresentOnDisk: Boolean = false,
    val sourceZipSha256: String? = null,
)

data class ModelPackCompleteness(
    val packId: String,
    val installedCount: Int,
    val totalCount: Int,
    val isComplete: Boolean,
    val members: List<ModelPackMemberStatus>,
) {
    val unverifiedMembers: List<ModelPackMemberStatus>
        get() = members.filterNot { it.isVerifiedOnDisk }

    val missingFileNames: Set<String>
        get() = unverifiedMembers.mapTo(mutableSetOf()) { it.fileName }

    val localInstallZipShas: List<String>
        get() = unverifiedMembers.mapNotNull { it.sourceZipSha256 }.distinct()

    val presenceState: PackPresenceState
        get() {
            val missingMembers = unverifiedMembers
            return when {
                isComplete -> PackPresenceState.INSTALLED
                missingMembers.isNotEmpty() && missingMembers.all { it.isSourceZipPresentOnDisk } ->
                    PackPresenceState.ZIP_READY_TO_INSTALL
                else -> PackPresenceState.NEEDS_DOWNLOAD
            }
        }

    companion object {
        fun fromMembers(
            packId: String,
            members: List<ModelPackMemberStatus>,
        ): ModelPackCompleteness {
            val installedCount = members.count { it.isVerifiedOnDisk }
            val totalCount = members.size
            return ModelPackCompleteness(
                packId = packId,
                installedCount = installedCount,
                totalCount = totalCount,
                isComplete = installedCount == totalCount && totalCount > 0,
                members = members,
            )
        }
    }
}
