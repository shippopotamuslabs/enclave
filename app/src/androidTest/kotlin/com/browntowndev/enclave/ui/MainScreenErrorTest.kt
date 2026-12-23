package com.browntowndev.enclave.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.presentation.MainActivity
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import javax.inject.Inject

/**
 * Manual-only device/emulator test: there is no CI device-test lane
 * (the nightly emulator job was cut in ENC-568), so nothing runs this
 * automatically. Run it by hand against a device or emulator:
 * ```
 * ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
 * adb install -r app/build/outputs/apk/debug/app-debug.apk
 * adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
 * adb shell am instrument -w \
 *   -e class com.browntowndev.enclave.ui.MainScreenErrorTest \
 *   com.browntowndev.enclave.test/androidx.test.runner.AndroidJUnitRunner
 * ```
 *
 * Requires an API 35+ device or emulator. The test runs on JUnit 6
 * (Jupiter), which needs API 35. Devices below API 35 cannot run it,
 * even though `minSdk` is 34.
 */
@HiltAndroidTest
class MainScreenErrorTest {
    // ENC-889: Jupiter has no @Rule. Hilt injection runs from @BeforeEach;
    // the JUnit 4 compose rule is bridged by the shared ComposeRuleExtension,
    // mirroring the Robolectric unit tests (StreamingResponseHapticEffectLifecycleTest).
    val hiltRule = HiltAndroidRule(this)

    val androidComposeRule = createAndroidComposeRule<MainActivity>()

    @RegisterExtension
    val composeExtension = ComposeRuleExtension(androidComposeRule)

    @Inject
    lateinit var errorHandler: ViewModelErrorHandler

    @BeforeEach
    fun setup() {
        hiltRule.inject()
    }

    @Test
    fun snackbarIsDisplayedOnErrorEvent() =
        runTest {
            val errorMessage = "Test error message"

            // When
            errorHandler.handleError(
                ViewModelErrorRequest(
                    operationName = "app.test.error",
                    classification = FailureClassification.EXPECTED,
                    userMessage = errorMessage,
                    cause = RuntimeException(),
                    devMessage = "Dev message",
                ),
            )

            // Then (expected failures append the correlation reference)
            composeExtension.onNodeWithText(errorMessage, substring = true).assertIsDisplayed()
        }
}
