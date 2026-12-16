package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenManualFlowMirroringInViewModelTest {
    private fun findings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenManualFlowMirroringInViewModel(Config.empty), relativePath, code)

    @Test
    fun flagsCollectLambdaThatWritesStateInViewModel() {
        val count =
            findings(
                "feature/settings/src/main/kotlin/NewViewModel.kt",
                """
                class NewViewModel : ViewModel() {
                    private val _uiState = MutableStateFlow(Unit)
                    init {
                        viewModelScope.launch {
                            observeModels().collect { configs ->
                                _uiState.update { configs }
                            }
                        }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(1, count)
    }

    @Test
    fun flagsCollectInSuspendFunctionAndCoordinatorValueWrite() {
        val viewModelCount =
            findings(
                "app/src/main/kotlin/com/browntowndev/enclave/presentation/FreshViewModel.kt",
                """
                class FreshViewModel : ViewModel() {
                    private suspend fun collectStartupState() {
                        getAuthStateUseCase().collect { authState ->
                            _startupState.update { authState }
                        }
                    }
                }
                """.trimIndent(),
            )
        val coordinatorCount =
            findings(
                "feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/FreshCoordinator.kt",
                """
                class FreshCoordinator {
                    val packs = MutableStateFlow(emptyList<String>()).also { flow ->
                        scope.launch {
                            combine(a, b) { left, right -> left + right }.collect { flow.value = it }
                        }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(1, viewModelCount)
        assertEquals(1, coordinatorCount)
    }

    @Test
    fun flagsDelegateCollectLatestAndAliasedCollect() {
        val delegateCount =
            findings(
                "feature/settings/src/main/kotlin/FreshDelegate.kt",
                """
                class FreshDelegate {
                    fun start(scope: CoroutineScope) {
                        scope.launch {
                            settings.collectLatest { value -> _state.value = value }
                        }
                    }
                }
                """.trimIndent(),
            )
        val aliasedCount =
            findings(
                "feature/chat/src/main/kotlin/AliasedViewModel.kt",
                """
                import kotlinx.coroutines.flow.collect as mirror
                class AliasedViewModel : ViewModel() {
                    fun start() {
                        viewModelScope.launch { upstream.mirror { _state.update { it } } }
                    }
                }
                """.trimIndent(),
            )
        val callableRefCount =
            findings(
                "feature/chat/src/main/kotlin/RefViewModel.kt",
                """
                class RefViewModel : ViewModel() {
                    fun start() {
                        viewModelScope.launch { upstream.collect(::onValue) }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(1, delegateCount)
        assertEquals(1, aliasedCount)
        assertEquals(1, callableRefCount)
    }

    @Test
    fun allowsStateInWhileSubscribedAndZeroArgCollect() {
        val stateInCount =
            findings(
                "feature/settings/src/main/kotlin/GoodViewModel.kt",
                """
                class GoodViewModel : ViewModel() {
                    val uiState = upstream.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Unit)
                }
                """.trimIndent(),
            )
        val zeroArgCount =
            findings(
                "feature/settings/src/main/kotlin/TerminalViewModel.kt",
                """
                class TerminalViewModel : ViewModel() {
                    fun start() {
                        viewModelScope.launch {
                            observeDownloadWorkUseCase().takeWhile { info ->
                                _uiState.update { info }
                                true
                            }.collect()
                        }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(0, stateInCount)
        assertEquals(0, zeroArgCount)
    }

    @Test
    fun allowsAllowlistedDebtAndIgnoresOutOfScopeClasses() {
        val allowlisted =
            findings(
                "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/ChatViewModel.kt",
                """
                class ChatViewModel : ViewModel() {
                    init {
                        viewModelScope.launch {
                            activeChatIdFlow.collect { chatId -> onActiveChatChanged(chatId) }
                        }
                    }
                }
                """.trimIndent(),
            )
        val service =
            findings(
                "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/service/ChatInferenceService.kt",
                """
                class ChatInferenceService {
                    fun start() {
                        scope.launch { states.collect { state -> render(state) } }
                    }
                }
                """.trimIndent(),
            )
        val composable =
            findings(
                "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/ChatRoute.kt",
                """
                @Composable
                fun ChatRoute(viewModel: ChatViewModel) {
                    LaunchedEffect(Unit) {
                        viewModel.shareUiEvents.collect { event -> onEvent(event) }
                    }
                }
                """.trimIndent(),
            )
        val coreUiCoordinator =
            findings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/download/InFeatureOptionalPackCoordinator.kt",
                """
                class InFeatureOptionalPackCoordinator {
                    fun start() {
                        scope.launch { observePrompt().collect { prompt -> _state.value = prompt } }
                    }
                }
                """.trimIndent(),
            )
        val testSource =
            findings(
                "feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/ChatViewModelTest.kt",
                """
                class ChatViewModelTest {
                    fun subscribe() {
                        backgroundScope.launch { viewModel.uiState.collect { } }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(0, allowlisted)
        assertEquals(0, service)
        assertEquals(0, composable)
        assertEquals(0, coreUiCoordinator)
        assertEquals(0, testSource)
    }

    @Test
    fun flagsEachCollectOnceWhenANestedHelperIsNotItselfInScope() {
        val count =
            findings(
                "feature/studio/src/main/kotlin/NestedViewModel.kt",
                """
                class NestedViewModel : ViewModel() {
                    private class Helper {
                        fun bind() {
                            scope.launch { ticks.collect { tick -> _state.value = tick } }
                        }
                    }
                    init {
                        viewModelScope.launch { models.collect { model -> _state.update { model } } }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(2, count)
    }

    @Test
    fun blanketSuppressionFlagsThisRule() {
        val count =
            countFindings(
                ForbiddenBlanketSuppression(Config.empty),
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                @Suppress("ForbiddenManualFlowMirroringInViewModel")
                class Probe
                """.trimIndent(),
            )
        assertEquals(1, count)
    }
}
