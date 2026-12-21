package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenJUnit4InTestsTest {
    private fun findings(
        relativePath: String,
        code: String,
    ): Int =
        countFindings(
            ForbiddenJUnit4InTests(Config.empty),
            relativePath,
            code,
        )

    private fun unitTestFindings(code: String): Int =
        findings("feature/chat/src/test/kotlin/SampleTest.kt", code)

    @Test
    fun flagsJUnit4TestImportInUnitTest() {
        assertEquals(
            1,
            unitTestFindings(
                """
                import org.junit.Test
                class SampleTest { @Test fun x() {} }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsJUnit4LifecycleRuleAndAssertImports() {
        assertEquals(
            4,
            unitTestFindings(
                """
                import org.junit.After
                import org.junit.Assert.assertEquals
                import org.junit.Before
                import org.junit.Rule
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsAssertWildcardAndJUnitWildcardImports() {
        assertEquals(
            2,
            unitTestFindings(
                """
                import org.junit.Assert.*
                import org.junit.*
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsAliasedJUnit4Import() {
        assertEquals(
            1,
            unitTestFindings(
                """
                import org.junit.Test as JUnit4Test
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsJUnit5ImportsInUnitTest() {
        assertEquals(
            0,
            unitTestFindings(
                """
                import org.junit.jupiter.api.Assertions.assertEquals
                import org.junit.jupiter.api.BeforeEach
                import org.junit.jupiter.api.Test
                import org.junit.platform.commons.annotation.Testable
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsJUnit4ComposeRunnerBridgeTypes() {
        // GitHubConnectionSectionTest migration bridge: JUnit 5 test driving
        // the JUnit 4 AndroidComposeTestRule via Description/Statement.
        assertEquals(
            0,
            unitTestFindings(
                """
                import org.junit.jupiter.api.Test
                import org.junit.runner.Description
                import org.junit.runners.model.Statement
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsAllowlistedLegacyFile() {
        assertEquals(
            0,
            findings(
                "feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/MessageBubbleTest.kt",
                """
                import org.junit.Rule
                import org.junit.Test
                import org.junit.runner.RunWith
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsSameImportsInNonAllowlistedUnitTest() {
        assertEquals(
            2,
            findings(
                "feature/chat/src/test/kotlin/com/browntowndev/enclave/feature/chat/components/NewMessageBubbleTest.kt",
                """
                import org.junit.Rule
                import org.junit.Test
                import org.junit.runner.RunWith
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresJUnit4ImportsInMainSource() {
        assertEquals(
            0,
            findings(
                "feature/chat/src/main/kotlin/Sample.kt",
                """
                import org.junit.Test
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresAndroidTestSources() {
        // Scope is unit tests only (ENC-903); androidTest deliberately uncovered.
        assertEquals(
            0,
            findings(
                "app/src/androidTest/kotlin/SampleTest.kt",
                """
                import org.junit.Test
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresScreenshotTestSources() {
        assertEquals(
            0,
            findings(
                "app/src/screenshotTest/kotlin/SampleScreenshotTest.kt",
                """
                import org.junit.Test
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowlistEntriesAreExactUnitTestPaths() {
        assertEquals(42, ForbiddenJUnit4InTests.ALLOWLISTED_FILE_SUFFIXES.size)
        assertEquals(
            true,
            ForbiddenJUnit4InTests.ALLOWLISTED_FILE_SUFFIXES.all { suffix ->
                suffix.startsWith("/") && suffix.contains("/src/test/") && suffix.endsWith("Test.kt")
            },
        )
    }
}
