package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenAndroidTypesInUiStateTest {
    private val rule = ForbiddenAndroidTypesInUiState(Config.empty)

    @Test
    fun flagsContextImportAndParameterInPresentationModel() {
        assertEquals(
            2,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatModels.kt",
                """
                import android.content.Context

                enum class ChatModeUi {
                    FAST,
                    ;

                    fun label(context: Context): String = context.toString()
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsBitmapTypeInUiStateFile() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/studio/src/main/kotlin/GalleryUiState.kt",
                """
                data class GalleryUiState(
                    val preview: Bitmap,
                )
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresAndroidxAnnotations() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatModels.kt",
                """
                import androidx.annotation.StringRes

                enum class ChatModeUi(
                    @param:StringRes val displayNameRes: Int,
                )
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresAndroidTypesOutsidePresentationModels() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/ChatTopBar.kt",
                """
                import android.content.Context

                fun label(context: Context): String = context.toString()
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
                "feature/chat/src/test/kotlin/ChatModels.kt",
                """
                import android.content.Context

                fun label(context: Context) = Unit
                """.trimIndent(),
            ),
        )
    }
}
