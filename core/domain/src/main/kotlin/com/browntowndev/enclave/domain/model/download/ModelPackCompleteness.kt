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
    val presenceState: PackPresenceState
        get() =
            when {
                isComplete -> PackPresenceState.INSTALLED
                members.any { !it.isVerifiedOnDisk } &&
                    members.filterNot { it.isVerifiedOnDisk }.all { it.isSourceZipPresentOnDisk } ->
                    PackPresenceState.ZIP_READY_TO_INSTALL
                else -> PackPresenceState.NEEDS_DOWNLOAD
            }
}
