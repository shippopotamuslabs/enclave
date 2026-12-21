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
 * Flags JUnit 4 imports in unit-test sources (`src/test/`): the direct
 * types in `org.junit` (`Test`, `Before`, `After`, `BeforeClass`,
 * `AfterClass`, `Rule`, `ClassRule`, `FixMethodOrder`, `Ignore`, `Assume`,
 * `AssumptionViolatedException`, and `Assert` incl. static member and
 * wildcard imports), everything under `org.junit.rules.*`, and the
 * test-runner types under `org.junit.runners.*` (incl. wildcards).
 * Mirrors [ForbiddenMockKInTests] (import-directive check) and the
 * shrinking in-rule path allowlists of [ForbiddenPortInViewModel] /
 * [ForbiddenManualFlowMirroringInViewModel]: the allowlist below holds
 * the exact legacy files censused at introduction; entries only shrink
 * as later slices migrate files — entries are removed, never added.
 *
 * Runner classification of the censused legacy files: most use
 * `@RunWith(RobolectricTestRunner::class)` with Compose
 * `createComposeRule()` under `@get:Rule` (androidx.compose.ui.test.junit4).
 * These are legacy debt, not a permanent exemption: Robolectric ships a
 * Jupiter extension (`RobolectricExtension`, already used by migrated
 * tests) and Compose rules can be bridged or migrated in later slices.
 * The remaining plain adapter tests use only JUnit 4 `@Test`/`Assert`
 * with no runner; the easiest first migration slice.
 *
 * Bridge carve-out (deliberate, not an oversight):
 * `GitHubConnectionSectionTest` is already JUnit 5 and is NOT allowlisted:
 * it only bridges the JUnit 4 `AndroidComposeTestRule` via
 * `org.junit.runner.Description` / `org.junit.runners.model.Statement`.
 * Those are runner/rule *execution machinery* that the bridged rule
 * exposes — `Description` describes the rule and `Statement` is the rule
 * body — not test-authoring APIs a migrated test can replace with
 * Jupiter. The `org.junit.runner.*` package (incl. `RunWith`) and the
 * `org.junit.runners.model.*` subpackage are therefore not flagged,
 * while `org.junit.rules.*` and the rest of `org.junit.runners.*` (e.g.
 * `org.junit.runners.JUnit4`) are test-authoring APIs and are flagged.
 *
 * Scope is unit tests only. `src/androidTest/` (AndroidJUnit4 /
 * instrumentation — genuinely JUnit 4 bound) and `src/screenshotTest/`
 * are deliberately not covered yet; see ENC-903.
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
        if (!TestPathFilters.isUnitTestSource(path) ||
            EnclavePathFilters.isAllowlistedFile(path, ALLOWLISTED_FILE_SUFFIXES)
        ) {
            return
        }

        val resolved = ImportDirectiveResolution.resolve(importDirective) ?: return
        if (!isForbiddenJUnit4Import(resolved)) {
            return
        }

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(importDirective),
                message =
                    "Forbidden JUnit 4 import `${resolved.fqName}` in unit tests. " +
                        "Use JUnit 5 (org.junit.jupiter.api) instead. See contracts/UNIT_TESTING.md.",
            ),
        )
    }

    private fun isForbiddenJUnit4Import(resolved: ResolvedImport): Boolean {
        val fqName = resolved.fqName
        if (fqName in FORBIDDEN_IMPORTS) return true
        // Static Assert members (`org.junit.Assert.assertEquals`) and the
        // `org.junit.Assert.*` wildcard (fqName `org.junit.Assert`, isAllUnder).
        if (fqName.startsWith(ASSERT_PACKAGE_PREFIX)) return true
        if (resolved.isAllUnder && fqName == JUNIT_PACKAGE) return true
        if (fqName == RULES_PACKAGE || fqName.startsWith(RULES_PACKAGE_PREFIX)) {
            // `org.junit.rules.*` wildcard has fqName == the package itself.
            return resolved.isAllUnder || fqName.startsWith(RULES_PACKAGE_PREFIX)
        }
        // `org.junit.runners.*`: test-runner APIs, except the model
        // subpackage, which is bridge execution machinery (see KDoc).
        if (fqName == RUNNERS_MODEL_PACKAGE || fqName.startsWith(RUNNERS_MODEL_PREFIX)) return false
        if (fqName == RUNNERS_PACKAGE) return resolved.isAllUnder
        return fqName.startsWith(RUNNERS_PACKAGE_PREFIX)
    }

    companion object {
        const val RULE_ID = "ForbiddenJUnit4InTests"

        private const val ASSERT_PACKAGE_PREFIX = "org.junit.Assert."
        private const val JUNIT_PACKAGE = "org.junit"
        private const val RULES_PACKAGE = "org.junit.rules"
        private const val RULES_PACKAGE_PREFIX = "org.junit.rules."
        private const val RUNNERS_PACKAGE = "org.junit.runners"
        private const val RUNNERS_PACKAGE_PREFIX = "org.junit.runners."
        private const val RUNNERS_MODEL_PACKAGE = "org.junit.runners.model"
        private const val RUNNERS_MODEL_PREFIX = "org.junit.runners.model."

        private val FORBIDDEN_IMPORTS: Set<String> =
            setOf(
                "org.junit.Test",
                "org.junit.Before",
                "org.junit.After",
                "org.junit.BeforeClass",
                "org.junit.AfterClass",
                "org.junit.Rule",
                "org.junit.ClassRule",
                "org.junit.FixMethodOrder",
                "org.junit.Ignore",
                "org.junit.Assume",
                "org.junit.AssumptionViolatedException",
                "org.junit.Assert",
            )

        // Exact legacy unit-test paths still on JUnit 4 at introduction;
        // entries only shrink. Remove an entry when its file migrates
        // to JUnit 5; never add entries.
        private val ALLOWLISTED_FILE_SUFFIXES: Set<String> =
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
