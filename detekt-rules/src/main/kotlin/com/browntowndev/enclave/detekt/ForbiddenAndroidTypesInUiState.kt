package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtTypeReference

/**
 * Presentation models stay free of Android framework types (ENC-901).
 * Screens resolve resources with Compose; state carries resource ids and
 * plain values. Zero allowlist. `androidx` is not `android`.
 */
class ForbiddenAndroidTypesInUiState(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "Presentation models must not reference android.* types, Context, Drawable, Uri, or Bitmap. " +
                    "Pass resource ids and plain values, and resolve them in the composable.",
            debt = Debt.FIVE_MINS,
        )

    private var inScope: Boolean = false

    override fun visitKtFile(file: KtFile) {
        val path = file.virtualFilePath ?: ""
        inScope = PresentationStateTargets.isPresentationModelFile(path)
        super.visitKtFile(file)
    }

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        if (!inScope) return
        val imported = ImportDirectiveResolution.resolve(importDirective)?.fqName ?: return
        if (!imported.startsWith("android.")) return
        report(importDirective, imported)
    }

    override fun visitTypeReference(typeReference: KtTypeReference) {
        super.visitTypeReference(typeReference)
        if (!inScope) return
        val text = typeReference.text.filterNot { it.isWhitespace() }
        val flagged = FLAGGED_SIMPLE_NAMES.firstOrNull { name -> text == name || text.endsWith(".$name") }
        if (flagged == null && !text.startsWith("android.")) return
        report(typeReference, flagged ?: text)
    }

    private fun report(
        element: KtElement,
        symbol: String,
    ) {
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(element),
                message =
                    "Presentation model must not reference `$symbol`. " +
                        "Keep Android types out of state and resolve resources in the composable (ENC-901).",
            ),
        )
    }

    companion object {
        const val RULE_ID = "ForbiddenAndroidTypesInUiState"
        private val FLAGGED_SIMPLE_NAMES = listOf("Context", "Drawable", "Uri", "Bitmap")
    }
}
