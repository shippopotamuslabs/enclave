package com.browntowndev.enclave.application.usecase.studio

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.media.ShareMediaPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.auth.deriveAccountPresence
import com.browntowndev.enclave.application.port.repository.StudioAlbumAsset
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.repository.UiSelectionPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveStudioAlbumsUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        operator fun invoke(): Flow<List<StudioAlbumAsset>> = repository.observeAllAlbums()
    }

class ObserveStudioMediaUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        operator fun invoke(): Flow<List<StudioMediaAsset>> = repository.observeAllMedia()
    }

/** Combined ephemeral + persisted studio media keyed by asset id (ENC-12). */
class ObserveChatStudioMediaUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        operator fun invoke(): Flow<Map<String, StudioMediaAsset>> =
            kotlinx.coroutines.flow.combine(
                repository.observeEphemeralMedia(),
                repository.observeAllMedia(),
            ) { ephemeral, persisted -> (ephemeral + persisted).associateBy { it.id } }
    }

class CreateStudioAlbumUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        suspend operator fun invoke(name: String) = repository.createAlbum(name)
    }

class RenameStudioAlbumUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        suspend operator fun invoke(
            albumId: String,
            name: String,
        ) = repository.renameAlbum(albumId, name)
    }

class DeleteStudioMediaUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        suspend operator fun invoke(id: String) = repository.deleteMedia(id)
    }

class DeleteStudioAlbumUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        suspend operator fun invoke(id: String) = repository.deleteAlbum(id)
    }

class MoveStudioMediaToAlbumUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        suspend operator fun invoke(
            mediaIds: List<String>,
            targetAlbumId: String,
        ) = repository.moveMediaToAlbum(mediaIds, targetAlbumId)
    }

class ShareStudioMediaUseCase
    @Inject
    constructor(
        private val shareMediaPort: ShareMediaPort,
    ) {
        operator fun invoke(
            uris: List<String>,
            mimeType: String,
        ) = shareMediaPort.shareMedia(uris, mimeType)
    }

class ObserveDefaultModelAssignmentsUseCase
    @Inject
    constructor(
        private val repository: DefaultModelPort,
    ) {
        operator fun invoke(): Flow<List<DefaultModelAssignment>> = repository.observeDefaults()
    }

class GetMediaProvidersUseCase
    @Inject
    constructor(
        private val repository: MediaProviderPort,
        private val authManager: AuthManagerPort,
        private val settingsPort: SettingsPort,
    ) {
        operator fun invoke(): Flow<List<MediaProviderAsset>> =
            kotlinx.coroutines.flow.combine(
                repository.getMediaProviders(),
                authManager.authState,
                settingsPort.settingsFlow,
            ) { providers, authState, settings ->
                val presence =
                    deriveAccountPresence(
                        authenticated =
                            when (authState) {
                                is AuthState.Authenticated -> true
                                AuthState.Unauthenticated -> false
                                else -> null
                            },
                        choice = settings.accountPresenceChoice,
                    )
                if (presence == AccountPresence.NoAccount) emptyList() else providers
            }
    }

class GetSelectedStudioMediaTypeUseCase
    @Inject
    constructor(
        private val repository: UiSelectionPort,
    ) {
        operator fun invoke(): Flow<MediaCapability> = repository.selectedStudioMediaType
    }

class SetSelectedStudioMediaTypeUseCase
    @Inject
    constructor(
        private val repository: UiSelectionPort,
    ) {
        suspend operator fun invoke(type: MediaCapability) = repository.setStudioMediaType(type)
    }

class ObserveEphemeralStudioMediaUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        operator fun invoke(): Flow<List<StudioMediaAsset>> = repository.observeEphemeralMedia()
    }

class PromoteEphemeralMediaUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        suspend operator fun invoke(
            mediaId: String,
            targetAlbumId: String,
        ) = repository.promoteEphemeralMedia(mediaId, targetAlbumId)
    }

class AddEphemeralMediaUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        suspend operator fun invoke(asset: StudioMediaAsset) = repository.addEphemeralMedia(asset)
    }

class GetStudioMediaByIdUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        suspend operator fun invoke(id: String) = repository.getMediaById(id)
    }

class RemoveEphemeralMediaUseCase
    @Inject
    constructor(
        private val repository: StudioPort,
    ) {
        suspend operator fun invoke(id: String) = repository.removeEphemeralMedia(id)
    }
