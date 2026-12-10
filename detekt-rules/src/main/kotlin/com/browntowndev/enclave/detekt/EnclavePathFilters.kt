package com.browntowndev.enclave.detekt

internal object EnclavePathFilters {
    private val EXEMPT_PATH_MARKERS =
        listOf(
            "/core/presentation/ui/theme/",
            "/core/presentation/ui/component/",
            "/detekt-rules/",
            "/test/",
            "/androidTest/",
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

    fun isDomainMain(path: String): Boolean = path.contains("/core/domain/src/main/", ignoreCase = true)

    fun isFeatureModule(path: String): Boolean {
        if (isExempt(path)) {
            return false
        }
        return path.contains("/feature/", ignoreCase = true)
    }
}
