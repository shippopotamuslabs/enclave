package com.browntowndev.enclave.detekt

internal object EnclavePathFilters {
    // Real paths are module dir core/presentation/ui + package core/ui
    // (…/enclave/core/ui/theme/, …/enclave/core/ui/component/); the old
    // "/core/presentation/ui/theme/" markers never matched (ENC-651).
    private val EXEMPT_PATH_MARKERS =
        listOf(
            "/core/ui/theme/",
            "/core/ui/component/",
            "/detekt-rules/",
            "/test/",
            "/androidTest/",
            "/screenshotTest/",
        )

    private val ENFORCED_PATH_MARKERS =
        listOf(
            "/feature/",
            "/app/",
        )

    fun isExempt(path: String): Boolean =
        EXEMPT_PATH_MARKERS.any { marker -> path.contains(marker, ignoreCase = true) }

    fun isEnforced(path: String): Boolean {
        if (isExempt(path)) {
            return false
        }
        return ENFORCED_PATH_MARKERS.any { marker -> path.contains(marker, ignoreCase = true) }
    }

    fun isDetektRulesSource(path: String): Boolean = path.contains("/detekt-rules/", ignoreCase = true)

    fun isMainSource(path: String): Boolean = path.contains("/src/main/", ignoreCase = true)

    /** Enforced feature/app sources under `src/main`. */
    fun isEnforcedMain(path: String): Boolean = isEnforced(path) && isMainSource(path)

    /**
     * Compose call sites that must collect with the lifecycle (ENC-899):
     * feature and app `src/main`, plus `:core:presentation:ui` `src/main`.
     */
    fun isPresentationComposeMain(path: String): Boolean =
        isEnforcedMain(path) ||
            (
                isMainSource(path) &&
                    !TestPathFilters.isTestSource(path) &&
                    path.contains("/core/presentation/ui/src/main/", ignoreCase = true)
            )

    /**
     * Handwritten production sources. Test trees and this rules module
     * stay out of scope. Shared by the production concurrency rules.
     */
    fun isProductionMain(path: String): Boolean =
        isMainSource(path) && !TestPathFilters.isTestSource(path) && !isDetektRulesSource(path)

    /**
     * True when [path] ends with one of [suffixes] after backslash
     * normalization. Matching is case-sensitive; callers that need
     * ignore-case keep their own check.
     */
    fun isAllowlistedFile(
        path: String,
        suffixes: Set<String>,
    ): Boolean {
        val normalized = path.replace('\\', '/')
        return suffixes.any { suffix -> normalized.endsWith(suffix) }
    }

    fun isDomainMain(path: String): Boolean = path.contains("/core/domain/src/main/", ignoreCase = true)

    fun isApplicationMain(path: String): Boolean = path.contains("/core/application/src/main/", ignoreCase = true)

    // ENC-781: logging is forbidden in both inner layers (domain + application).
    fun isDomainOrApplicationMain(path: String): Boolean = isDomainMain(path) || isApplicationMain(path)

    // ENC-781: shared components in :core:presentation:ui under the core/ui/component
    // package tree are in scope for ForbiddenDomainTypeInComposable even though
    // isFeatureModule exempts them as shared UI implementation zone.
    fun isCoreUiComponentMain(path: String): Boolean =
        path.contains("/core/presentation/ui/src/main/", ignoreCase = true) &&
            path.contains("/core/ui/component/", ignoreCase = true)

    fun isFeatureModule(path: String): Boolean {
        if (isExempt(path)) {
            return false
        }
        return path.contains("/feature/", ignoreCase = true)
    }
}
