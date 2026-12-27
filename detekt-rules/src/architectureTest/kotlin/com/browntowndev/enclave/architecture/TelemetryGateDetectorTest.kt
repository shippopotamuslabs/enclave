package com.browntowndev.enclave.architecture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Synthetic tests for [TelemetryGateDetector] and the shared
 * any-token alias expansion in [ArchitectureTestSupport]
 * (`tokenResolvesToAnyTarget` / `typeTextResolvesToAnyTarget`),
 * ENC-1173 slice 3 review. These live in the `architectureTest`
 * source set with the detector (mirroring how
 * `DaoDispatcherKonsistTest` pins `DaoDispatcherDetector`
 * synthetically): the `test` source set cannot see
 * `architectureTest` classes. The census in
 * `TelemetryGateKonsistTest` remains the integration check.
 */
class TelemetryGateDetectorTest {

    // -- Shared resolver: ArchitectureTestSupport --------------------

    @Test
    fun `shared resolver follows an alias chain to the target`() {
        val aliases =
            mapOf(
                "com.example.A" to aliasTarget("B"),
                "com.example.B" to aliasTarget("TelemetryEventPort"),
            )
        assertTrue(
            ArchitectureTestSupport.tokenResolvesToAnyTarget(
                token = "A",
                packageName = PKG,
                imports = importsOf("A" to "com.example.A", "B" to "com.example.B"),
                declaredFqNames = DECLARED,
                aliasTargets = aliases,
                targetFqNames = setOf(PORT_FQ),
            ),
        )
    }

    @Test
    fun `shared resolver terminates on an alias cycle without the target`() {
        val aliases =
            mapOf(
                "com.example.A" to aliasTarget("B"),
                "com.example.B" to aliasTarget("A"),
            )
        assertFalse(
            ArchitectureTestSupport.tokenResolvesToAnyTarget(
                token = "A",
                packageName = PKG,
                imports = importsOf("A" to "com.example.A", "B" to "com.example.B"),
                declaredFqNames = DECLARED,
                aliasTargets = aliases,
                targetFqNames = setOf(PORT_FQ),
            ),
        )
    }

    @Test
    fun `shared resolver finds the target inside a generic alias target`() {
        val aliases = mapOf("com.example.P" to aliasTarget("Provider<TelemetryEventPort>"))
        assertTrue(
            ArchitectureTestSupport.tokenResolvesToAnyTarget(
                token = "P",
                packageName = PKG,
                imports = importsOf("P" to "com.example.P"),
                declaredFqNames = DECLARED,
                aliasTargets = aliases,
                targetFqNames = setOf(PORT_FQ),
            ),
        )
    }

    @Test
    fun `shared resolver rejects a non-target token`() {
        assertFalse(
            ArchitectureTestSupport.tokenResolvesToAnyTarget(
                token = "String",
                packageName = PKG,
                imports = PORT_IMPORTS,
                declaredFqNames = DECLARED,
                aliasTargets = emptyMap(),
                targetFqNames = setOf(PORT_FQ),
            ),
        )
    }

    // -- Declared types through the detector -------------------------

    @Test
    fun `generic-wrapped port type resolves`() {
        assertTrue(
            TelemetryGateDetector.typeResolvesToPort("Provider<TelemetryEventPort>", CONTEXT),
        )
        assertFalse(
            TelemetryGateDetector.typeResolvesToPort("Provider<String>", CONTEXT),
        )
    }

    @Test
    fun `declared type behind an alias cycle does not resolve`() {
        val aliases =
            mapOf(
                "com.example.A" to aliasTarget("B"),
                "com.example.B" to aliasTarget("A"),
            )
        assertFalse(
            TelemetryGateDetector.typeResolvesToPort(
                "A",
                resolutionContext(imports = importsOf("A" to "com.example.A"), aliasTargets = aliases),
            ),
        )
    }

    @Test
    fun `generic alias target resolves through the detector`() {
        val aliases = mapOf("com.example.P" to aliasTarget("Provider<TelemetryEventPort>"))
        assertTrue(
            TelemetryGateDetector.typeResolvesToPort(
                "P",
                resolutionContext(imports = importsOf("P" to "com.example.P"), aliasTargets = aliases),
            ),
        )
    }

    // -- Extension declared-segment scanner --------------------------

    @Test
    fun `extension segment stops at the initializer equals`() {
        assertEquals(
            "Int",
            TelemetryGateDetector.extensionDeclaredTypeText("val String.p: Int = 1", "String", "p"),
        )
    }

    @Test
    fun `extension segment does not cut on by inside parentheses`() {
        assertEquals(
            "Foo(by = 1)",
            TelemetryGateDetector.extensionDeclaredTypeText("val String.p: Foo(by = 1) = x", "String", "p"),
        )
    }

    @Test
    fun `extension segment does not cut on get inside brackets`() {
        assertEquals(
            "Foo[get]",
            TelemetryGateDetector.extensionDeclaredTypeText("val String.p: Foo[get] = x", "String", "p"),
        )
    }

    @Test
    fun `extension segment does not cut on equals and by inside generic annotation arguments`() {
        assertEquals(
            "Foo<Bar(by = 1)>",
            TelemetryGateDetector.extensionDeclaredTypeText("val String.p: Foo<Bar(by = 1)> = x", "String", "p"),
        )
    }

    @Test
    fun `extension segment stops at get and by keywords`() {
        assertEquals(
            "Int",
            TelemetryGateDetector.extensionDeclaredTypeText("val String.p: Int get() = 1", "String", "p"),
        )
        assertEquals(
            "Int",
            TelemetryGateDetector.extensionDeclaredTypeText("val String.p: Int by lazy { 1 }", "String", "p"),
        )
    }

    @Test
    fun `extension property without a declared type has no segment`() {
        assertNull(
            TelemetryGateDetector.extensionDeclaredTypeText("val String.p get() = \"x\"", "String", "p"),
        )
        assertNull(
            TelemetryGateDetector.extensionDeclaredTypeText("val String.p = \"x\"", "String", "p"),
        )
    }

    // -- Property resolution: inferred fallback ----------------------

    @Test
    fun `extension property without declared type resolves through its getter`() {
        // Konsist reports the receiver type as the property type for
        // extensions; the detector must ignore that spelling and scan
        // the getter instead (slice 3 Correctness 1).
        assertTrue(
            resolves(
                propertyTexts(
                    propertyName = "scratchGetterExt",
                    isExtension = true,
                    fullText = "val String.scratchGetterExt get() = scratchRegistry as TelemetryEventPort",
                    getterText = "get() = scratchRegistry as TelemetryEventPort",
                    receiverText = "String",
                    declaredTypeText = "String",
                ),
            ),
        )
    }

    @Test
    fun `plain getter-only property resolves through its getter`() {
        assertTrue(
            resolves(
                propertyTexts(
                    propertyName = "p",
                    fullText = "val p get() = scratchRegistry as TelemetryEventPort",
                    getterText = "get() = scratchRegistry as TelemetryEventPort",
                ),
            ),
        )
    }

    @Test
    fun `inferred delegate resolves through the full text`() {
        assertTrue(
            resolves(
                propertyTexts(
                    propertyName = "p",
                    fullText = "val p by lazy { make() as TelemetryEventPort }",
                    hasDelegate = true,
                ),
            ),
        )
    }

    @Test
    fun `extension delegate scan excludes the receiver type`() {
        assertFalse(
            resolves(
                propertyTexts(
                    propertyName = "p",
                    isExtension = true,
                    fullText = "val TelemetryEventPort.p by lazy { \"x\" }",
                    hasDelegate = true,
                    receiverText = "TelemetryEventPort",
                    declaredTypeText = "TelemetryEventPort",
                ),
            ),
        )
    }

    @Test
    fun `extension receiver with a declared String type does not resolve`() {
        assertFalse(
            resolves(
                propertyTexts(
                    propertyName = "scratchRecv",
                    isExtension = true,
                    fullText = "val TelemetryEventPort.scratchRecv: String = \"x\"",
                    valueText = "\"x\"",
                    receiverText = "TelemetryEventPort",
                    declaredTypeText = "TelemetryEventPort",
                ),
            ),
        )
    }

    @Test
    fun `extension without declared type and a String getter does not resolve`() {
        assertFalse(
            resolves(
                propertyTexts(
                    propertyName = "p",
                    isExtension = true,
                    fullText = "val TelemetryEventPort.p get() = \"x\"",
                    getterText = "get() = \"x\"",
                    receiverText = "TelemetryEventPort",
                    declaredTypeText = "TelemetryEventPort",
                ),
            ),
        )
    }

    // -- Property resolution: anonymous objects ----------------------

    @Test
    fun `declared type with an anonymous object in its getter resolves`() {
        assertTrue(
            resolves(
                propertyTexts(
                    propertyName = "handler",
                    fullText = "val handler: Any get() = object { val p: TelemetryEventPort = TODO() }",
                    getterText = "get() = object { val p: TelemetryEventPort = TODO() }",
                    declaredTypeText = "Any",
                ),
            ),
        )
    }

    @Test
    fun `declared type with an anonymous object in its delegate resolves`() {
        assertTrue(
            resolves(
                propertyTexts(
                    propertyName = "handler",
                    fullText = "val handler: Any by lazy { object : Any() { val p: TelemetryEventPort = TODO() } }",
                    hasDelegate = true,
                    declaredTypeText = "Any",
                ),
            ),
        )
    }

    @Test
    fun `declared type getter port token without an anonymous object does not resolve`() {
        assertFalse(
            resolves(
                propertyTexts(
                    propertyName = "handler",
                    fullText = "val handler: Any get() = scratchRegistry as TelemetryEventPort",
                    getterText = "get() = scratchRegistry as TelemetryEventPort",
                    declaredTypeText = "Any",
                ),
            ),
        )
    }

    private fun resolves(texts: TelemetryGateDetector.PropertyTexts): Boolean =
        TelemetryGateDetector.propertyResolvesToPort(texts, CONTEXT)

    private fun resolutionContext(
        imports: ArchitectureTestSupport.FileImports = PORT_IMPORTS,
        aliasTargets: Map<String, ArchitectureTestSupport.TypeAliasTarget> = emptyMap(),
    ): TelemetryResolutionContext = TelemetryResolutionContext(PKG, imports, DECLARED, aliasTargets)

    private fun propertyTexts(
        propertyName: String,
        isExtension: Boolean = false,
        fullText: String,
        valueText: String? = null,
        getterText: String? = null,
        hasDelegate: Boolean = false,
        receiverText: String? = null,
        declaredTypeText: String? = null,
    ): TelemetryGateDetector.PropertyTexts =
        TelemetryGateDetector.PropertyTexts(
            propertyName = propertyName,
            isExtension = isExtension,
            fullText = fullText,
            valueText = valueText,
            getterText = getterText,
            hasDelegate = hasDelegate,
            receiverText = receiverText,
            declaredTypeText = declaredTypeText,
        )

    private fun aliasTarget(targetText: String): ArchitectureTestSupport.TypeAliasTarget =
        ArchitectureTestSupport.TypeAliasTarget(
            targetText = targetText,
            packageName = PKG,
            imports = PORT_IMPORTS,
        )

    private fun importsOf(vararg entries: Pair<String, String>): ArchitectureTestSupport.FileImports =
        ArchitectureTestSupport.FileImports(
            localNameToFqName = PORT_IMPORTS.localNameToFqName + entries.toMap(),
            wildcardPackages = emptySet(),
        )

    private companion object {
        private const val PKG = "com.example"

        private const val PORT_FQ = TelemetryGateDetector.PORT_FQ_NAME

        private val PORT_IMPORTS =
            ArchitectureTestSupport.FileImports(
                localNameToFqName =
                    mapOf(
                        "TelemetryEventPort" to PORT_FQ,
                        "Provider" to "javax.inject.Provider",
                    ),
                wildcardPackages = emptySet(),
            )

        private val DECLARED =
            setOf(
                PORT_FQ,
                "javax.inject.Provider",
                "com.example.A",
                "com.example.B",
                "com.example.P",
            )

        /** Default synthetic resolution inputs, built once for the property/type tests. */
        private val CONTEXT = TelemetryResolutionContext(PKG, PORT_IMPORTS, DECLARED, emptyMap())
    }
}
