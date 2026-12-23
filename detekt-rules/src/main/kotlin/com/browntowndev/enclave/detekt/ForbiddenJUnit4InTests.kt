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
 * Flags JUnit 4 imports in unit-test (`src/test/`) and instrumented-test
 * (`src/androidTest/`, ENC-889) sources: the direct
 * types in `org.junit` (`Test`, `Before`, `After`, `BeforeClass`,
 * `AfterClass`, `Rule`, `ClassRule`, `FixMethodOrder`, `Ignore`, `Assume`,
 * `AssumptionViolatedException`, and `Assert` incl. static member and
 * wildcard imports), everything under `org.junit.rules.*`, and the
 * test-runner types under `org.junit.runners.*` (incl. wildcards).
 * Mirrors [ForbiddenMockKInTests] (import-directive check) and the
 * shrinking in-rule path allowlists of [ForbiddenPortInViewModel] /
 * [ForbiddenManualFlowMirroringInViewModel]. The allowlist is empty:
 * every file censused at introduction migrated to Jupiter in ENC-903
 * slices (Robolectric via `RobolectricExtension`, Compose rules via
 * the shared `ComposeRuleExtension` bridge), and ENC-889 migrated
 * the last entry (`UnlockVaultScreenTest`) plus both `:app`
 * instrumented tests. Entries only shrink; never add one — migrate
 * the file instead.
 *
 * Bridge carve-out (deliberate, not an oversight):
 * already-JUnit 5 bridged tests are NOT allowlisted: they use the shared
 * `ComposeRuleExtension` (`:core:presentation:ui` testFixtures), which only
 * bridges the JUnit 4 `AndroidComposeTestRule` via
 * `org.junit.runner.Description` / `org.junit.runners.model.Statement`.
 * Those are runner/rule *execution machinery* that the bridged rule
 * exposes — `Description` describes the rule and `Statement` is the rule
 * body — not test-authoring APIs a migrated test can replace with
 * Jupiter. The `org.junit.runner.*` package (incl. `RunWith`) and the
 * `org.junit.runners.model.*` subpackage are therefore not flagged,
 * while `org.junit.rules.*` and the rest of `org.junit.runners.*` (e.g.
 * `org.junit.runners.JUnit4`) are test-authoring APIs and are flagged.
 *
 * ENC-889 extended the scope to `src/androidTest/`: both `:app`
 * instrumented tests migrated to Jupiter (Hilt via `@BeforeEach`
 * injection, Compose via the shared `ComposeRuleExtension` bridge) and
 * run on the JUnit Platform through the mannodermaus android-junit
 * plugin applied in `:app`. `src/screenshotTest/` stays uncovered
 * (AGP screenshot suites generate their own JUnit 4 runner classes;
 * the authored `@PreviewTest` files import no JUnit types), as do
 * `src/testFixtures/` bridge machinery and `:macrobenchmark`
 * `src/main` (the JUnit 4-only `benchmark-macro-junit4`
 * `BaselineProfileRule` has no Jupiter variant).
 */
class ForbiddenJUnit4InTests(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "Do not import JUnit 4 in tests. Use JUnit 5 " +
                    "(org.junit.jupiter.api.Test, @BeforeEach/@AfterEach, extensions) instead.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)

        val path = importDirective.containingKtFile.virtualFilePath ?: return
        if (
            !(TestPathFilters.isUnitTestSource(path) || TestPathFilters.isAndroidTestSource(path)) ||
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
                    "Forbidden JUnit 4 import `${resolved.fqName}` in tests. " +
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

        // Exact legacy test paths still on JUnit 4 at introduction;
        // entries only shrink. Remove an entry when its file migrates
        // to JUnit 5; never add entries. Empty since ENC-889 migrated
        // the last entry (UnlockVaultScreenTest) and both androidTest
        // files; kept as the shrink-only record of that mechanism.
        private val ALLOWLISTED_FILE_SUFFIXES: Set<String> = emptySet()
    }
}
