package com.browntowndev.enclave.titlegen

import androidx.test.platform.app.InstrumentationRegistry
import com.browntowndev.enclave.application.port.inference.ChatTitleGeneratorPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.TitleGenHarnessDiagnostics
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Device/emulator harness for the on-device chat title generator.
 *
 * Install and run:
 * ```
 * ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
 * adb install -r app/build/outputs/apk/debug/app-debug.apk
 * adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
 * adb shell am instrument -w \
 *   -e class com.browntowndev.enclave.titlegen.ChatTitleGeneratorHarnessTest \
 *   com.browntowndev.enclave.test/androidx.test.runner.AndroidJUnitRunner
 * ```
 *
 * Optional prompt override:
 * `-e prompt "debug 500 errors in production"`
 *
 * Requires an API 35+ device or emulator. The tests run on JUnit 6
 * (Jupiter), which needs API 35. Devices below API 35 cannot run them,
 * even though `minSdk` is 34.
 */
@HiltAndroidTest
class ChatTitleGeneratorHarnessTest {
    // ENC-889: Jupiter has no @Rule; inject from @BeforeEach (the rule's
    // only test-visible effect here) instead of @get:Rule + @Before.
    val hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var titleGenerator: ChatTitleGeneratorPort

    @Inject
    lateinit var utilityModelFilePort: UtilityModelFilePort

    @Inject
    lateinit var loggingPort: LoggingPort

    @BeforeEach
    fun setup() {
        hiltRule.inject()
    }

    @Test
    fun runDefaultPromptHarness() =
        runBlocking {
            val prompt =
                InstrumentationRegistry.getArguments().getString("prompt")
                    ?: "How do I use rememberSaveable in Compose?"
            runHarness(prompt)
        }

    @Test
    fun runShortGreetingHarness() =
        runBlocking {
            runHarness("hello")
        }

    @Test
    fun runDebug500Harness() =
        runBlocking {
            runHarness("debug 500 errors in production")
        }

    private suspend fun runHarness(prompt: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val report =
            TitleGenHarnessDiagnostics.run(
                context = context,
                utilityModelFilePort = utilityModelFilePort,
                userPrompt = prompt,
                portGenerateTitle = { userPrompt -> titleGenerator.generateTitle(userPrompt) },
                loggingPort = loggingPort,
            )
        report.toLogString().lines().forEach { line ->
            loggingPort.info(TitleGenHarnessDiagnostics.LOG_TAG, line)
        }
        if (report.sanitizedTitle == null) {
            fail<Nothing>("Title generation failed. Full harness report:\n${report.toLogString()}")
        }
        assertNotNull(report.portGenerateTitle)
    }
}