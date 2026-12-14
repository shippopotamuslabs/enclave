package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression

/**
 * Enforces [contracts/UI_DESIGN_SPEC.md] §4 — feature and app modules must use Enclave*
 * components, not raw Material Compose imports, and must not read chrome tokens
 * (colors, typography, shapes) through `MaterialTheme`. Token reads go through
 * `EnclaveThemeAccessor` / the spec instead (ENC-22 flip, ENC-420).
 *
 * The one allowance: bridge-fed container slots with no spec equivalent
 * ([ALLOWED_CONTAINER_SLOTS]) stay readable — the ENC-418/419 precedent for
 * `errorContainer`/`onErrorContainer` and `secondaryContainer`/
 * `onSecondaryContainer` pairs. A bare `MaterialTheme.colorScheme` (or
 * `.typography`/`.shapes`) read is a chrome read and is flagged; only a direct
 * read of an allowlisted slot is exempt.
 */
class ForbiddenMaterialComposeInFeatures(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenMaterialComposeInFeatures",
            severity = Severity.CodeSmell,
            description =
                "Feature and app modules must not import raw Material Compose UI APIs or read " +
                    "MaterialTheme chrome tokens. Use EnclaveThemeAccessor and Enclave* components " +
                    "from :core:presentation:ui instead; bridge-fed container color slots remain allowed.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)

        val path = importDirective.containingKtFile.virtualFilePath ?: return
        if (!EnclavePathFilters.isEnforced(path)) {
            return
        }

        val importPath = importDirective.importPath?.pathStr ?: return
        if (importPath !in FORBIDDEN_IMPORTS) {
            return
        }

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(importDirective),
                message =
                    "Forbidden Material import `$importPath` in enforced module. " +
                        "See contracts/UI_DESIGN_SPEC.md §4.",
            ),
        )
    }

    // Qualified-expression dispatch differs across PSI/runtime versions, so all
    // three entry points funnel into checkChromeRead, which deduplicates by
    // expression identity so a chain still reports exactly once.
    override fun visitKtFile(file: org.jetbrains.kotlin.psi.KtFile) {
        handledQualified.clear()
        super.visitKtFile(file)
    }


    override fun visitQualifiedExpression(expression: KtQualifiedExpression) {
        super.visitQualifiedExpression(expression)
        checkChromeRead(expression)
    }

    override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
        super.visitDotQualifiedExpression(expression)
        checkChromeRead(expression)
    }

    override fun visitSafeQualifiedExpression(expression: KtSafeQualifiedExpression) {
        super.visitSafeQualifiedExpression(expression)
        checkChromeRead(expression)
    }

    private val handledQualified = mutableSetOf<KtQualifiedExpression>()

    private fun checkChromeRead(expression: KtQualifiedExpression) {
        if (!handledQualified.add(expression)) {
            return
        }
        // Only the outermost link of a chain is evaluated, exactly once.
        if (expression.parent is KtQualifiedExpression) {
            return
        }

        val path = expression.containingKtFile.virtualFilePath ?: return
        if (!EnclavePathFilters.isEnforced(path)) {
            return
        }

        // Walk to the chain root, collecting selector names root-first:
        // e.g. MaterialTheme.colorScheme.primary.copy(..) -> [colorScheme, primary, copy].
        val segments = mutableListOf<String?>()
        var current: KtQualifiedExpression? = expression
        var root: KtSimpleNameExpression? = null
        while (current != null) {
            segments.add(simpleName(current.selectorExpression))
            val receiver = current.receiverExpression
            if (receiver is KtQualifiedExpression) {
                current = receiver
            } else {
                root = receiver as? KtNameReferenceExpression
                current = null
            }
        }
        if (root?.getReferencedName() != "MaterialTheme") {
            return
        }
        segments.reverse()

        val property = segments.firstOrNull() ?: return
        if (property !in CHROME_PROPERTIES) {
            return
        }
        val slot = segments.getOrNull(1)
        if (property == "colorScheme" && slot in ALLOWED_CONTAINER_SLOTS) {
            return
        }

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Forbidden MaterialTheme chrome read `${expression.text.take(MAX_MESSAGE_TEXT)}` " +
                        "in enforced module. Read the spec via EnclaveThemeAccessor instead " +
                        "(bridge-fed container slots $ALLOWED_CONTAINER_SLOTS remain allowed). " +
                        "See contracts/UI_DESIGN_SPEC.md §4.",
            ),
        )
    }

    private fun simpleName(selector: org.jetbrains.kotlin.psi.KtExpression?): String? =
        when (selector) {
            is KtNameReferenceExpression -> selector.getReferencedName()
            is KtCallExpression -> (selector.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            else -> null
        }

    companion object {
        /** `MaterialTheme` properties whose reads are chrome token reads. */
        val CHROME_PROPERTIES: Set<String> = setOf("colorScheme", "typography", "shapes")

        /**
         * Bridge-fed container slots with no `EnclaveColors` equivalent
         * (ENC-418/419 precedent): direct reads stay allowed in features.
         */
        val ALLOWED_CONTAINER_SLOTS: Set<String> =
            setOf("errorContainer", "onErrorContainer", "secondaryContainer", "onSecondaryContainer")

        private const val MAX_MESSAGE_TEXT = 80
        val FORBIDDEN_IMPORTS: Set<String> =
            setOf(
                // Enclave adaptation (ENC-22, flipped in ENC-420): MaterialTheme
                // chrome reads (colorScheme/typography/shapes) in features are
                // violations — see checkChromeRead. The MaterialTheme
                // import itself and Material 3 Scaffold stay allowed (container-slot
                // reads still need the import; ARCHITECTURE_RULES.md mandates the
                // M3 adaptive Scaffold). Only raw chrome components with Enclave*
                // equivalents are forbidden here.
                // Material 3 — surfaces & inputs
                "androidx.compose.material3.Button",
                "androidx.compose.material3.Card",
                "androidx.compose.material3.ElevatedButton",
                "androidx.compose.material3.ElevatedCard",
                "androidx.compose.material3.FilledTonalButton",
                "androidx.compose.material3.FilledTonalIconButton",
                "androidx.compose.material3.IconButton",
                "androidx.compose.material3.OutlinedButton",
                "androidx.compose.material3.OutlinedCard",
                "androidx.compose.material3.OutlinedIconButton",
                "androidx.compose.material3.OutlinedTextField",
                "androidx.compose.material3.Surface",
                "androidx.compose.material3.TextButton",
                "androidx.compose.material3.TextField",
                "androidx.compose.material3.TopAppBar",
                "androidx.compose.material3.CenterAlignedTopAppBar",
                "androidx.compose.material3.SmallTopAppBar",
                "androidx.compose.material3.MediumTopAppBar",
                "androidx.compose.material3.LargeTopAppBar",
                "androidx.compose.material3.FilterChip",
                "androidx.compose.material3.InputChip",
                "androidx.compose.material3.SuggestionChip",
                "androidx.compose.material3.AssistChip",
                "androidx.compose.material3.ModalBottomSheet",
                "androidx.compose.material3.BottomSheetScaffold",
                // ENC-779: dialog, switch, divider, and progress chrome all
                // have Enclave* primitives (EnclaveAlertDialog,
                // EnclaveToggleRow/EnclaveSwitch, EnclaveDivider,
                // EnclaveCircularProgressIndicator).
                "androidx.compose.material3.AlertDialog",
                "androidx.compose.material3.CircularProgressIndicator",
                "androidx.compose.material3.HorizontalDivider",
                "androidx.compose.material3.Switch",
                // Material 2 (legacy)
                "androidx.compose.material.Button",
                "androidx.compose.material.Card",
                "androidx.compose.material.IconButton",
                "androidx.compose.material.OutlinedTextField",
                "androidx.compose.material.Surface",
                "androidx.compose.material.TextField",
                "androidx.compose.material.TopAppBar",
            )
    }
}
