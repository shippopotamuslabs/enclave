package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * Lazy lists keep item state by key (ENC-902). `items` and `itemsIndexed`
 * inside a lazy container must pass an explicit `key`. A missing argument
 * or `key = null` falls back to index identity. Zero allowlist.
 */
class RequireStableKeysInLazyLists(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "items and itemsIndexed inside LazyColumn, LazyRow, and lazy grids " +
                    "must pass an explicit key.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        val path = file.virtualFilePath ?: return
        if (!EnclavePathFilters.isPresentationComposeMain(path)) return
        val itemNames = itemCallNames(file)
        val containers = lazyContainerNames(file)
        file.collectDescendantsOfType<KtCallExpression>().forEach { call ->
            val name = call.referencedCalleeName() ?: return@forEach
            if (name !in itemNames) return@forEach
            if (!isInsideLazyContainer(call, containers)) return@forEach
            if (hasStableKey(call)) return@forEach
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(call),
                    message =
                        "Pass a stable key to `$name`. " +
                            "Lazy lists must not identify items by position (ENC-902).",
                ),
            )
        }
    }

    private fun itemCallNames(file: KtFile): Set<String> =
        ImportDirectiveResolution.localCalleeNames(
            file = file,
            fqNames = ITEM_FQ_NAMES,
            defaultNames = ITEM_NAMES,
            includeDefaultsUnconditionally = true,
        )

    private fun lazyContainerNames(file: KtFile): Set<String> =
        ImportDirectiveResolution.localCalleeNames(
            file = file,
            fqNames = CONTAINER_FQ_NAMES,
            defaultNames = CONTAINER_NAMES,
            includeDefaultsUnconditionally = true,
        )

    private fun isInsideLazyContainer(
        call: KtCallExpression,
        containers: Set<String>,
    ): Boolean {
        var current = call.parent
        while (current != null) {
            if (current is KtCallExpression && current.referencedCalleeName() in containers) {
                return true
            }
            current = current.parent
        }
        return false
    }

    private fun hasStableKey(call: KtCallExpression): Boolean {
        val key =
            call.valueArguments.firstOrNull { argument ->
                argument.getArgumentName()?.asName?.asString() == "key"
            } ?: return false
        val expression = key.getArgumentExpression() ?: return false
        return expression !is KtConstantExpression || expression.text != "null"
    }

    companion object {
        const val RULE_ID = "RequireStableKeysInLazyLists"
        private val ITEM_NAMES = setOf("items", "itemsIndexed")
        private val CONTAINER_NAMES =
            setOf(
                "LazyColumn",
                "LazyRow",
                "LazyVerticalGrid",
                "LazyHorizontalGrid",
                "LazyVerticalStaggeredGrid",
            )
        private val ITEM_FQ_NAMES =
            setOf(
                "androidx.compose.foundation.lazy.items",
                "androidx.compose.foundation.lazy.itemsIndexed",
                "androidx.compose.foundation.lazy.grid.items",
                "androidx.compose.foundation.lazy.grid.itemsIndexed",
                "androidx.compose.foundation.lazy.staggeredgrid.items",
                "androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed",
            )
        private val CONTAINER_FQ_NAMES =
            setOf(
                "androidx.compose.foundation.lazy.LazyColumn",
                "androidx.compose.foundation.lazy.LazyRow",
                "androidx.compose.foundation.lazy.grid.LazyVerticalGrid",
                "androidx.compose.foundation.lazy.grid.LazyHorizontalGrid",
                "androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid",
            )
    }
}
