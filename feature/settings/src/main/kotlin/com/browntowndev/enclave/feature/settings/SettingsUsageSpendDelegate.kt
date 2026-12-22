package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.inference.GetProvidedMonthlyUsageUseCase
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update

/**
 * Owns the usage-spend sheet's Provided-pool fetch (ENC-1155), following
 * the delegate pattern of [SettingsAssignmentsDelegate] and the sibling
 * [com.browntowndev.enclave.application.usecase.telemetry
 * .ObserveUsageSpendSummaryUseCase] flow collection in the ViewModel:
 * the fetch is a flow keyed on sheet-open requests, not a launch from
 * the sheet toggle. Each open bumps [openRequests]; `flatMapLatest`
 * cancels any in-flight fetch and the new collection first emits
 * `null` (clearing the previous result, rendered as Loading while the
 * sheet is visible) before refetching, so a stale result from a prior
 * open/account state never flashes or applies.
 */
internal class SettingsUsageSpendDelegate
    @Inject
    constructor(
        private val getProvidedMonthlyUsageUseCase: GetProvidedMonthlyUsageUseCase,
    ) {
        fun onShowUsageSpendSheet(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            openRequests: MutableStateFlow<Int>,
            show: Boolean,
        ) {
            sheetVisibility.update { it.copy(usageSpend = show) }
            if (show) {
                openRequests.update { it + 1 }
            }
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        fun providedMonthlyUsageFlow(openRequests: Flow<Int>): Flow<ProvidedMonthlyUsageResult?> =
            openRequests.flatMapLatest { request ->
                if (request == 0) {
                    flowOf(null)
                } else {
                    flow {
                        emit(null)
                        emit(getProvidedMonthlyUsageUseCase())
                    }
                }
            }
    }
