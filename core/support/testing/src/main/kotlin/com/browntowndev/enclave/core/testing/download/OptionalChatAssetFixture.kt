package com.browntowndev.enclave.core.testing.download

import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat

/**
 * Shared optional chat-model asset fixture (ENC-784), consolidating the former
 * per-module `optionalChatAsset()` copies in `:core:domain`, `:core:application`,
 * and `:feature:download` tests.
 *
 * Defaults reproduce the former `feature/download` copy; pass overrides for the
 * fields on which the former domain/application copies differed (`id`,
 * `displayName`, `huggingFaceModelName`, file names, `sha256`, `sizeInBytes`,
 * `modelFileFormat`, `configurations`) to reproduce those copies exactly.
 */
fun optionalChatAsset(
    id: String = "chat-1",
    displayName: String = "Local Chat",
    huggingFaceModelName: String = "test/chat",
    remoteFileName: String = "chat.gguf",
    localFileName: String = "chat.gguf",
    sha256: String = "chat-sha",
    sizeInBytes: Long = 256L,
    modelFileFormat: ModelFileFormat = ModelFileFormat.GGUF,
    configurations: List<LocalModelConfiguration> = emptyList(),
): LocalModelAsset =
    LocalModelAsset(
        metadata =
            LocalModelMetadata(
                id = LocalModelId(id),
                displayName = displayName,
                huggingFaceModelName = huggingFaceModelName,
                remoteFileName = remoteFileName,
                localFileName = localFileName,
                sha256 = sha256,
                sizeInBytes = sizeInBytes,
                modelFileFormat = modelFileFormat,
                requirement = CatalogAssetRequirement.OPTIONAL,
            ),
        configurations = configurations,
    )
