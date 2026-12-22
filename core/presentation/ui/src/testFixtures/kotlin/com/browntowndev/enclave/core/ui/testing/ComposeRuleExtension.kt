package com.browntowndev.enclave.core.ui.testing

import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.InvocationInterceptor
import org.junit.jupiter.api.extension.ReflectiveInvocationContext
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.lang.reflect.Method

/**
 * Bridges the JUnit 4 [AndroidComposeTestRule] into Jupiter via its `apply`
 * statement, so Robolectric Compose tests can run under JUnit 5 (ENC-903).
 * Shared home for the bridge copies that lived in individual feature test
 * source sets. Delegates the [ComposeContentTestRule] surface so callers use
 * the extension directly instead of reaching through [rule].
 */
class ComposeRuleExtension(
    val rule: ComposeContentTestRule = createComposeRule(),
) : InvocationInterceptor, ComposeContentTestRule by rule {
    override fun interceptTestMethod(
        invocation: InvocationInterceptor.Invocation<Void?>,
        invocationContext: ReflectiveInvocationContext<Method>,
        extensionContext: ExtensionContext,
    ) {
        val method = invocationContext.executable
        val description = Description.createTestDescription(extensionContext.requiredTestClass.name, method.name)
        val statement = object : Statement() { override fun evaluate() { invocation.proceed() } }
        rule.apply(statement, description).evaluate()
    }
}
