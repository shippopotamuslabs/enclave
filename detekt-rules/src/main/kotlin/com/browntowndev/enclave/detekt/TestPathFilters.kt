package com.browntowndev.enclave.detekt

internal object TestPathFilters {
    private val TEST_PATH_MARKERS =
        listOf(
            "/test/",
            "/androidTest/",
            "/screenshotTest/",
        )

    fun isTestSource(path: String): Boolean =
        TEST_PATH_MARKERS.any { marker -> path.contains(marker, ignoreCase = true) }

    /** Unit-test sources under `src/test/` (not `androidTest`/`screenshotTest`); backslashes normalized. */
    fun isUnitTestSource(path: String): Boolean =
        path.replace('\\', '/').contains("/src/test/", ignoreCase = true)

    fun isViewModelTest(path: String): Boolean =
        isTestSource(path) && path.endsWith("ViewModelTest.kt", ignoreCase = true)
}
