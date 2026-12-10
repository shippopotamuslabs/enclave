package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.domain.model.artifact.MimeType
import javax.inject.Inject

/**
 * Persists the user's chosen export format for an artifact (ENC-525).
 * Extracted so presentation coordinators no longer inject [ChatPort]
 * directly for this write.
 */
class UpdateArtifactExportPreferenceUseCase
    @Inject
    constructor(
        private val chatRepository: ChatPort,
    ) {
        suspend operator fun invoke(
            artifactId: String,
            format: MimeType,
        ) {
            chatRepository.updateArtifactExportPreference(artifactId = artifactId, format = format)
        }
    }
