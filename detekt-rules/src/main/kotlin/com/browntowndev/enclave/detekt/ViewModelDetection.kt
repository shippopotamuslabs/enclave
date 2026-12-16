package com.browntowndev.enclave.detekt

import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtTypeAlias
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Shared ViewModel recognition for the ViewModel detekt rules.
 *
 * A class counts as a ViewModel when its supertype chain reaches `ViewModel`
 * or `AndroidViewModel`. The chain is resolved transitively through classes
 * and typealiases declared in the same file, so an intermediate app base such
 * as `abstract class Base : ViewModel()` followed by
 * `class FooViewModel : Base()` is still enforced. Supertypes named
 * `*ViewModel` that are declared in another file (unresolvable from
 * single-file PSI) are treated as intermediate ViewModel bases by naming
 * convention, e.g. `class FooViewModel : BaseViewModel()`.
 */
internal object ViewModelDetection {
    private val DIRECT_VIEW_MODEL_TYPES = setOf("ViewModel", "AndroidViewModel")

    /**
     * A class, not an interface, enum, or annotation, whose supertype chain
     * is a ViewModel. [isViewModelClass] stays the chain check alone.
     */
    fun isConcreteViewModelClass(klass: KtClass): Boolean {
        if (klass.isInterface() || klass.isEnum() || klass.isAnnotation()) return false
        return isViewModelClass(klass)
    }

    /**
     * Nearest enclosing class for which [predicate] is true. [cache] stores
     * the predicate result per class so a file walk does not recompute it.
     */
    fun nearestAncestorClass(
        element: KtElement,
        cache: MutableMap<KtClass, Boolean>,
        predicate: (KtClass) -> Boolean,
    ): KtClass? =
        element.parents.filterIsInstance<KtClass>().firstOrNull { candidate ->
            cache.getOrPut(candidate) { predicate(candidate) }
        }

    fun isViewModelClass(klass: KtClass): Boolean {
        val fileSupertypes = collectFileSupertypes(klass)
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.addAll(klass.superTypeListEntries.mapNotNull { entry -> entry.typeAsUserType?.referencedName })
        while (queue.isNotEmpty()) {
            val name = queue.removeFirst()
            if (!visited.add(name)) continue
            if (name in DIRECT_VIEW_MODEL_TYPES || name.endsWith("ViewModel")) return true
            queue.addAll(fileSupertypes[name].orEmpty())
        }
        return false
    }

    private fun collectFileSupertypes(klass: KtClass): Map<String, List<String>> {
        val file = klass.containingKtFile
        val byName = mutableMapOf<String, List<String>>()
        file.collectDescendantsOfType<KtClass>().forEach { declared ->
            val declaredName = declared.name ?: return@forEach
            byName[declaredName] =
                declared.superTypeListEntries.mapNotNull { entry -> entry.typeAsUserType?.referencedName }
        }
        file.collectDescendantsOfType<KtTypeAlias>().forEach { alias ->
            val aliasName = alias.name ?: return@forEach
            val targetName =
                alias.text
                    .substringAfter('=', "")
                    .replace(Regex("\\s+"), "")
                    .substringBefore('<')
                    .substringAfterLast('.')
                    .removeSuffix("?")
                    .takeIf { it.isNotEmpty() }
            if (targetName != null) {
                byName[aliasName] = listOf(targetName)
            }
        }
        return byName
    }
}