package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// ENC-779 tests for ForbiddenMaterialComposeInFeatures, moved out of EnclaveRulesTest.
class ForbiddenMaterialComposeInFeaturesTest {
    private fun materialChromeFindings(
        relativeDir: String,
        code: String,
    ): Int =
        countFindings(
            ForbiddenMaterialComposeInFeatures(Config.empty),
            "$relativeDir/Probe.kt",
            code,
        )

    @Test
    fun materialImports_flagExpandedForbiddenImportsInFeatures() {
        val findings =
            materialChromeFindings(
                "feature/chat/src/main/kotlin",
                """
                import androidx.compose.material3.AlertDialog
                import androidx.compose.material3.CircularProgressIndicator
                import androidx.compose.material3.HorizontalDivider
                import androidx.compose.material3.Switch
                fun f() {}
                """.trimIndent(),
            )
        assertEquals(4, findings)
    }

    @Test
    fun materialImports_allowEnclavePrimitivesInFeatures() {
        val findings =
            materialChromeFindings(
                "feature/chat/src/main/kotlin",
                """
                import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
                import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
                fun f() {}
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun materialImports_allowExpandedImportsInCoreUiImplementationZone() {
        val findings =
            materialChromeFindings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/enclave/Probe.kt",
                """
                import androidx.compose.material3.Switch
                fun f() {}
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }
}
