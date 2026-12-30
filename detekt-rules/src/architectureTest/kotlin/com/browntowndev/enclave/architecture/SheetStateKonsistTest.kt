package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Cross-module real-AST sheet-state check for Enclave (ENC-1341).
 *
 * All production sources (the `app` shell, every `core` subproject, and
 * every `feature` subproject, via the shared
 * `ArchitectureTestSupport` production walk) are loaded once with
 * Konsist and the check below runs over that scope:
 * every `rememberModalBottomSheetState` call in production passes
 * `skipPartiallyExpanded = true` (ENC-1341: the Material default
 * targets a `PartiallyExpanded` anchor that short sheet content
 * never creates, which crashes `AnchoredDraggableState`).
 *
 * Calls are located in each file's body text after imports are
 * removed, and each call's argument list is read with the shared
 * balanced-parenthesis walk in `ArchitectureTestSupport`.
 */
class SheetStateKonsistTest {
    private val productionScope: KoScope by lazy { ArchitectureTestSupport.loadProductionScope() }

    @Test
    fun `every rememberModalBottomSheetState in production skips partially expanded`() {
        val violations = mutableListOf<String>()
        var matchedCalls = 0
        productionScope.files.forEach { file ->
            val relativePath = ArchitectureTestSupport.relativePath(file)
            val text = ArchitectureTestSupport.bodyTextWithoutImports(file)
            SHEET_STATE_CALL_REGEX.findAll(text).forEach { match ->
                matchedCalls++
                val openParenIndex = match.range.last
                val closeParenIndex = ArchitectureTestSupport.balancedParenEnd(text, openParenIndex) - 1
                val arguments =
                    if (closeParenIndex > openParenIndex && text[closeParenIndex] == ')') {
                        text.substring(openParenIndex + 1, closeParenIndex).replace(Regex("\\s+"), "")
                    } else {
                        ""
                    }
                if (!SKIP_PARTIALLY_EXPANDED_REGEX.containsMatchIn(arguments)) {
                    violations += "$relativePath: rememberModalBottomSheetState($arguments)"
                }
            }
        }

        assertTrue(
            matchedCalls >= 20,
            "Expected the sheet-state guard to match production calls, matched $matchedCalls",
        )
        assertTrue(
            violations.isEmpty(),
            "Every rememberModalBottomSheetState call in production must pass " +
                "skipPartiallyExpanded = true (ENC-1341):\n" +
                violations.joinToString("\n"),
        )
    }

    companion object {
        private val SHEET_STATE_CALL_REGEX =
            Regex("(?<![A-Za-z0-9_.])(?:androidx\\.compose\\.material3\\.)?rememberModalBottomSheetState\\s*\\(")

        private val SKIP_PARTIALLY_EXPANDED_REGEX = Regex("(?:^|,)skipPartiallyExpanded=true(?:,|$)")
    }
}
