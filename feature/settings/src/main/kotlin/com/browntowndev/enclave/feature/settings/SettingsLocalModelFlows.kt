package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.LocalModelPresenceRow
import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.application.usecase.settings.SettingsLocalModelUseCases
import com.browntowndev.enclave.domain.model.config.LocalModelId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * Shared retrigger skeleton for one-shot settings snapshots: each new
 * trigger value cancels the in-flight fetch and emits a fresh snapshot.
 * Extracted from [SettingsViewModel] (ENC-525) so destination-scoped
 * configure ViewModels build the identical local-model slices.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T, R> retriggerOnDownloadInputs(
    trigger: Flow<T>,
    fetch: suspend (T) -> R,
): Flow<R> =
    trigger.flatMapLatest { value ->
        flow { emit(fetch(value)) }
    }

internal fun localModelPackRowsFlow(
    localModelUseCases: SettingsLocalModelUseCases,
    observeDownloadWorkUseCase: ObserveDownloadWorkUseCase,
): Flow<List<ModelPackSettingsRow>> =
    retriggerOnDownloadInputs(
        trigger =
            combine(
                localModelUseCases.getLocalModelAssets(),
                localModelUseCases.observeActiveUtilityModels(),
                observeDownloadWorkUseCase()
                    .map { snapshot ->
                        snapshot != null && (snapshot.isTerminalSuccess || snapshot.isTerminalFailure)
                    }.distinctUntilChanged(),
                localModelUseCases.observeOptionalPackDecisions(),
                localModelUseCases.observeFailedDownloadShas(),
            ) { _, _, _, _, failedShas ->
                failedShas
            },
    ) { failedShas ->
        localModelUseCases.getModelPacksForSettings(failedShas)
    }

internal fun localModelPresenceFlow(
    localModelUseCases: SettingsLocalModelUseCases,
    observeDownloadWorkUseCase: ObserveDownloadWorkUseCase,
): Flow<Map<LocalModelId, LocalModelPresenceRow>> =
    retriggerOnDownloadInputs(
        trigger =
            combine(
                localModelUseCases.getLocalModelAssets(),
                observeDownloadWorkUseCase()
                    .map { snapshot ->
                        snapshot != null && (snapshot.isTerminalSuccess || snapshot.isTerminalFailure)
                    }.distinctUntilChanged(),
                localModelUseCases.observeFailedDownloadShas(),
            ) { assets, _, failedShas ->
                assets to failedShas
            },
    ) { (assets, failedShas) ->
        localModelUseCases.getLocalModelPresenceForSettings(assets, failedShas)
    }
