package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenMutableUiStateTest {
    private val rule = ForbiddenMutableUiState(Config.empty)

    @Test
    fun flagsVarAndMutableListInUiState() {
        assertEquals(
            2,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatUiState.kt",
                """
                data class ChatUiState(
                    var title: String,
                    val items: MutableList<String>,
                )
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsMutableMapInStateDataClass() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/studio/src/main/kotlin/StudioModels.kt",
                """
                data class StudioMediaUi(
                    val rows: HashMap<String, String>,
                )
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsImmutableUiState() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatUiState.kt",
                """
                data class ChatUiState(
                    val title: String,
                    val items: List<String>,
                )
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresInfrastructureState() {
        assertEquals(
            0,
            countFindings(
                rule,
                "core/infrastructure/inference/src/main/kotlin/StreamState.kt",
                """
                data class StreamState(
                    var emittedAny: Boolean = false,
                )
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsInferredMutableFactories() {
        assertEquals(
            2,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatUiState.kt",
                """
                data class ChatUiState(
                    val items = mutableListOf<String>(),
                ) {
                    val cache = hashMapOf<String, String>()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsOtherMutableCollectionTypes() {
        assertEquals(
            2,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatUiState.kt",
                """
                data class ChatUiState(
                    val ids: HashSet<String>,
                    val pixels: IntArray,
                )
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresTypeNamesThatOnlyContainAMutableSubstring() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatUiState.kt",
                """
                data class ChatUiState(
                    val snapshot: MutableListSnapshot,
                    val key: HashMapKey,
                )
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresReadOnlyTypeWithMutableInitializer() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatUiState.kt",
                """
                data class ChatUiState(
                    val items: List<String> = mutableListOf(),
                )
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresTestSources() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/test/kotlin/ChatUiState.kt",
                """
                data class ChatUiState(
                    var title: String,
                )
                """.trimIndent(),
            ),
        )
    }
}
