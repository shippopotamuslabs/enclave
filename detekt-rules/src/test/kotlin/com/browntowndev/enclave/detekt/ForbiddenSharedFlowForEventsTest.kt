package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenSharedFlowForEventsTest {
    private val rule = ForbiddenSharedFlowForEvents(Config.empty)

    @Test
    fun flagsSharedFlowImportAndTypeInViewModel() {
        assertEquals(
            3,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                import kotlinx.coroutines.flow.MutableSharedFlow

                class ChatViewModel : ViewModel() {
                    val events: MutableSharedFlow<String> = MutableSharedFlow()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsSharedFlowParameterWithoutDirectImport() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                import kotlinx.coroutines.flow.*

                class ChatViewModel : ViewModel() {
                    fun on(events: SharedFlow<String>) = Unit
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsInferredMutableSharedFlowConstructor() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                class ChatViewModel : ViewModel() {
                    val events = MutableSharedFlow()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsAsSharedFlowCall() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                class ChatViewModel : ViewModel() {
                    val events = _events.asSharedFlow()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsStateFlowAndChannel() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                import kotlinx.coroutines.flow.MutableStateFlow
                import kotlinx.coroutines.flow.receiveAsFlow
                import kotlinx.coroutines.channels.Channel

                class ChatViewModel : ViewModel() {
                    private val events = Channel<String>(Channel.BUFFERED)
                    val eventsFlow = events.receiveAsFlow()
                    val state = MutableStateFlow("")
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresSharedFlowOutsideViewModel() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/EventBus.kt",
                """
                import kotlinx.coroutines.flow.MutableSharedFlow

                class EventBus {
                    val events: MutableSharedFlow<String> = MutableSharedFlow()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresNameThatOnlyContainsSharedFlow() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatViewModel.kt",
                """
                class ChatViewModel : ViewModel() {
                    val marker: NotSharedFlow = NotSharedFlow()
                }
                """.trimIndent(),
            ),
        )
    }
}
