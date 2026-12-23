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
    fun isUnitTestSource(path: String): Boolean = containsSourceDir(path, "/src/test/")

    /** Instrumented-test sources under `src/androidTest/`; backslashes normalized. */
    fun isAndroidTestSource(path: String): Boolean = containsSourceDir(path, "/src/androidTest/")

    private fun containsSourceDir(
        path: String,
        marker: String,
    ): Boolean = path.replace('\\', '/').contains(marker, ignoreCase = true)

    fun isViewModelTest(path: String): Boolean =
        isTestSource(path) && path.endsWith("ViewModelTest.kt", ignoreCase = true)
}
