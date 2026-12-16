package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNullableType
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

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

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val file = importDirective.containingKtFile
        val path = file.virtualFilePath ?: return
        if (!PresentationStateTargets.isPresentationSource(path)) return
        val resolved = ImportDirectiveResolution.resolve(importDirective) ?: return
        if (!resolved.fqName.startsWith("android.")) return
        val inModelFile = PresentationStateTargets.isPresentationModelFile(path)
        if (!inModelFile && !importReachesStateClass(file, resolved)) return
        report(importDirective, resolved.fqName)
    }

    override fun visitTypeReference(typeReference: KtTypeReference) {
        super.visitTypeReference(typeReference)
        if (!PresentationStateTargets.isAndroidTypeScope(typeReference)) return
        val userType = leafUserType(typeReference) ?: return
        val referenced = userType.referencedName ?: return
        val qualifier = userType.qualifier?.text?.filterNot { it.isWhitespace() }.orEmpty()
        val qualified = if (qualifier.isEmpty()) referenced else "$qualifier.$referenced"
        val matched = DomainTypeReference.firstMatchingSimpleName(referenced, FLAGGED_SIMPLE_NAMES)
        val androidFramework = DomainTypeReference.referencesAndroidFramework(qualified)
        if (matched == null && !androidFramework) return
        report(typeReference, matched ?: qualified)
    }

    private fun leafUserType(typeReference: KtTypeReference): KtUserType? {
        var current = typeReference.typeElement
        while (current is KtNullableType) {
            current = current.innerType
        }
        return current as? KtUserType
    }

    private fun importReachesStateClass(
        file: KtFile,
        resolved: ResolvedImport,
    ): Boolean {
        val stateClasses =
            file.collectDescendantsOfType<KtClass>().filter { klass ->
                PresentationStateTargets.isAndroidStateClass(klass.name.orEmpty())
            }
        if (stateClasses.isEmpty()) return false
        return stateClasses.any { klass ->
            klass.collectDescendantsOfType<KtTypeReference>().any { typeReference ->
                val text = typeReference.text
                if (resolved.isAllUnder) {
                    DomainTypeReference.firstMatchingSimpleName(text, FLAGGED_SIMPLE_NAMES) != null ||
                        DomainTypeReference.referencesAndroidFramework(text)
                } else {
                    DomainTypeReference.firstMatchingSimpleName(text, setOf(resolved.localName)) != null
                }
            }
        }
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
        private val FLAGGED_SIMPLE_NAMES = setOf("Context", "Drawable", "Uri", "Bitmap")
    }
}
