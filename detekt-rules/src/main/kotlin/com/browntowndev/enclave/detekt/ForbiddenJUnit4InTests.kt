package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces [contracts/UNIT_TESTING.md] — JUnit 5 (`org.junit.jupiter.api`)
 * in new tests; never JUnit 4 (`@Rule`, `@Test(expected=…)`).
 *
 * Flags JUnit 4 imports (`org.junit.Test`, `Before`, `After`, `BeforeClass`,
 * `AfterClass`, `Rule`, `Ignore`, and `Assert` incl. static member and
 * wildcard imports) in unit-test sources (`src/test/`). Mirrors
 * [ForbiddenMockKInTests] (import-directive check) and the shrinking
 * in-rule path allowlists of [ForbiddenPortInViewModel] /
 * [ForbiddenManualFlowMirroringInViewModel]: the allowlist below holds the
 * exact legacy files censused at ENC-903 introduction, so the ratchet only
 * shrinks as later slices migrate files — entries are removed, never added.
 *
 * Runner classification (ENC-903 census, 42 files):
 * - 38 use `@RunWith(RobolectricTestRunner::class)` with Compose
 *   `createComposeRule()` under `@get:Rule` (androidx.compose.ui.test.junit4).
 *   These are legacy debt, not a permanent exemption: Robolectric ships a
 *   Jupiter extension (`RobolectricExtension`, already used by migrated
 *   tests) and Compose rules can be bridged or migrated in later slices.
 * - 4 plain inference adapter tests use only JUnit 4 `@Test`/`Assert` with
 *   no runner; the easiest first migration slice.
 * - `GitHubConnectionSectionTest` is already JUnit 5 and is NOT allowlisted:
 *   it only bridges the JUnit 4 `AndroidComposeTestRule` via
 *   `org.junit.runner.Description` / `org.junit.runners.model.Statement`.
 *   Those bridge types (and `org.junit.runner.RunWith` alone) are not
 *   flagged; only the test-framework imports above are.
 *
 * Scope is unit tests only. `src/androidTest/` (2 files, AndroidJUnit4 /
 * instrumentation — genuinely JUnit 4 bound) and `src/screenshotTest/`
 * (0 JUnit 4 files) are deliberately not covered yet; see ENC-903.
 */
class ForbiddenJUnit4InTests(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "Do not import JUnit 4 in unit tests. Use JUnit 5 " +
                    "(org.junit.jupiter.api.Test, @BeforeEach/@AfterEach, extensions) instead.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)

        val path = importDirective.containingKtFile.virtualFilePath ?: return
        if (!isUnitTestSource(path) || EnclavePathFilters.isAllowlistedFile(path, ALLOWLISTED_FILE_SUFFIXES)) {
            return
        }

        val importPath = importDirective.importPath?.pathStr ?: return
        if (!isForbiddenJUnit4Import(importPath, importDirective.isAllUnder)) {
            return
        }

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(importDirective),
                message =
                    "Forbidden JUnit 4 import `$importPath` in unit tests. " +
                        "Use JUnit 5 (org.junit.jupiter.api) instead. See contracts/UNIT_TESTING.md.",
            ),
        )
    }

    private fun isUnitTestSource(path: String): Boolean =
        path.replace('\\', '/').contains(UNIT_TEST_PATH_MARKER, ignoreCase = true)

    private fun isForbiddenJUnit4Import(
        importPath: String,
        isWildcard: Boolean,
    ): Boolean =
        importPath in FORBIDDEN_IMPORTS ||
            importPath == ASSERT_WILDCARD ||
            importPath.startsWith(ASSERT_PACKAGE_PREFIX) ||
            importPath == JUNIT_WILDCARD ||
            // Wildcard directives report the bare package as pathStr.
            (isWildcard && importPath == JUNIT_PACKAGE)

    companion object {
        const val RULE_ID = "ForbiddenJUnit4InTests"

        private const val UNIT_TEST_PATH_MARKER = "/src/test/"
        private const val ASSERT_PACKAGE_PREFIX = "org.junit.Assert."
        private const val ASSERT_WILDCARD = "org.junit.Assert.*"
        private const val JUNIT_WILDCARD = "org.junit.*"
        private const val JUNIT_PACKAGE = "org.junit"

        private val FORBIDDEN_IMPORTS: Set<String> =
            setOf(
                "org.junit.Test",
                "org.junit.Before",
                "org.junit.After",
                "org.junit.BeforeClass",
                "org.junit.AfterClass",
                "org.junit.Rule",
                "org.junit.Ignore",
                "org.junit.Assert",
            )

        // ENC-903 legacy census (42 files): exact unit-test paths still on
        // JUnit 4 at introduction. Remove an entry when its file migrates
        // to JUnit 5; never add entries.
        val ALLOWLISTED_FILE_SUFFIXES: Set<String> =
            setOf(
                "/core/infrastructure/inference/src/test/kotlin/com/browntowndev/enclave/core/infrastructure/inference/GoogleImageGenerationAdapterTest.kt",
                "/core/infrastructure/inference/src/test/kotlin/com/browntowndev/enclave/core/infrastructure/inference/GoogleMusicGenerationAdapterTest.kt",
                "/core/infrastructure/inference/src/test/kotlin/com/browntowndev/enclave/core/infrastructure/inference/GoogleVideoGenerationAdapterTest.kt",
                "/core/infrastructure/inference/src/test/kotlin/com/browntowndev/enclave/core/infrastructure/inference/OpenAiImageGenerationAdapterTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/EnclaveSecondaryIconButtonTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/FullscreenMediaDetailTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/FullscreenMediaViewerTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/VideoPlayerTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/assignment/AssignmentSelectionBottomSheetTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/markdown/StreamableMarkdownTextRecompositionTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/sheet/CustomAnimationPromptPaneTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/sheet/MoveToAlbumBottomSheetTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/vault/VaultReauthBottomSheetTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/vault/VaultUnlockContentTddRedTest.kt",
                "/core/presentation/ui/src/test/kotlin/com/browntowndev/enclave/core/ui/component/vault/VaultUnlockContentTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/ArtifactExportWizardContentTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/ChatTopBarMenuTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/ChatTopBarOtherEntryTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/InputBarTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/LiveVoiceOverlayTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/MessageBubbleTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/MessageListKeyTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/StreamingResponseHapticEffectLifecycleTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/StreamingResponseHapticEffectTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/assistantresponse/AssistantResponseActionRowTelemetryTest.kt",
                "/feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/messagebubble/PlainTextClipDataTest.kt",
                "/feature/history/src/test/kotlin/com/browntowndev/enclave/feature/history/DeleteConfirmationDialogTest.kt",
                "/feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/AssignmentSelectionExtractionRegressionTest.kt",
                "/feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/ByokConfigureFormsTest.kt",
                "/feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/DeepSeekCredentialsFieldsTest.kt",
                "/feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/LocalModelConfigureScreenTest.kt",
                "/feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/LocalModelsSheetPresenceTest.kt",
                "/feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/SettingsMediaTasksRedTest.kt",
                "/feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/SettingsScreenTest.kt",
                "/feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/SettingsUsageSpendScreenTest.kt",
                "/feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/UnlockVaultScreenTest.kt",
                "/feature/studio/src/test/kotlin/com/browntowndev/enclave/feature/studio/GalleryScreenTest.kt",
                "/feature/studio/src/test/kotlin/com/browntowndev/enclave/feature/studio/StudioImageSettingsUiTest.kt",
                "/feature/studio/src/test/kotlin/com/browntowndev/enclave/feature/studio/StudioMediaTasksRedTest.kt",
                "/feature/studio-generation-service/src/test/kotlin/com/browntowndev/enclave/feature/studio/service/MultimediaGenerationServiceTest.kt",
                "/feature/studio-generation-service/src/test/kotlin/com/browntowndev/enclave/feature/studio/service/StudioGenerationIntentCodecOverrideTest.kt",
                "/feature/studio-generation-service/src/test/kotlin/com/browntowndev/enclave/feature/studio/service/StudioGenerationIntentCodecTest.kt",
            )
    }
}
