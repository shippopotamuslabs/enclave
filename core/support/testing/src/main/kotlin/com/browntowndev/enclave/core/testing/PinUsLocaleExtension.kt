package com.browntowndev.enclave.core.testing

import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import java.util.Locale

/**
 * A JUnit 5 extension that pins the default locale to [Locale.US] for
 * the duration of each test and restores the previous default after.
 *
 * Usage:
 * ```
 * @ExtendWith(PinUsLocaleExtension::class)
 * class MyTest {
 *     @Test
 *     fun myTest() { ... }
 * }
 * ```
 */
class PinUsLocaleExtension :
    BeforeEachCallback,
    AfterEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        context.getStore(NAMESPACE).put(KEY, Locale.getDefault())
        Locale.setDefault(Locale.US)
    }

    override fun afterEach(context: ExtensionContext) {
        val original = context.getStore(NAMESPACE).remove(KEY, Locale::class.java)
        if (original != null) {
            Locale.setDefault(original)
        }
    }

    private companion object {
        val NAMESPACE: ExtensionContext.Namespace =
            ExtensionContext.Namespace.create(PinUsLocaleExtension::class.java)
        const val KEY = "originalLocale"
    }
}
