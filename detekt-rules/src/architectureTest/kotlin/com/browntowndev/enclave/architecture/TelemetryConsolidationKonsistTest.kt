package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.KoModifier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * ENC-1283 Konsist guardrails for telemetry consolidation:
 * 1. Zero-loophole sealed event schema for `TelemetryEvent` and `SpanAttribute`.
 * 2. Direct logging/SDK import & call ban across extended shipped modules.
 * 3. `CrashBoundary` isolation from `:core:domain` and `:core:infrastructure:data`.
 */
class TelemetryConsolidationKonsistTest {
    @Test
    fun `TelemetryEvent and SpanAttribute subtypes contain no raw String, CharSequence, Throwable, or Any`() {
        val domainScope = ArchitectureTestSupport.loadScope("core/domain/src/main/kotlin")
        val allClasses = domainScope.classes(includeNested = true, includeLocal = false)
        val allObjects = domainScope.objects(includeNested = true)

        val allTypes: Map<String, TelemetryConsolidationDetector.TypeDecl> =
            (allClasses + allObjects).associate { decl ->
                val fqName = decl.fullyQualifiedName ?: decl.name
                val isValue = decl.hasModifier(KoModifier.VALUE)
                val isEnum = decl.hasModifier(KoModifier.ENUM)
                val properties =
                    if (decl is com.lemonappdev.konsist.api.declaration.KoClassDeclaration) {
                        val ctorProps =
                            decl.primaryConstructor?.parameters?.map { param ->
                                TelemetryConsolidationDetector.PropertyDecl(param.name, param.type.text)
                            }.orEmpty()
                        val bodyProps =
                            decl.properties(includeNested = false).mapNotNull { prop ->
                                val typeText = prop.type?.text ?: return@mapNotNull null
                                TelemetryConsolidationDetector.PropertyDecl(prop.name, typeText)
                            }
                        (ctorProps + bodyProps).distinctBy { it.name }
                    } else {
                        emptyList()
                    }
                val superTypes = decl.parents().map { it.text }
                fqName to TelemetryConsolidationDetector.TypeDecl(fqName, isValue, isEnum, properties, superTypes)
            }

        val aliases: Map<String, TelemetryConsolidationDetector.AliasDecl> =
            domainScope.typeAliases.associate { alias ->
                val pkg = alias.containingFile.packagee?.name.orEmpty()
                val fqName = alias.fullyQualifiedName ?: if (pkg.isEmpty()) alias.name else "$pkg.${alias.name}"
                val target = ArchitectureTestSupport.extractTypeAliasTargetText(alias.text).orEmpty()
                fqName to TelemetryConsolidationDetector.AliasDecl(fqName, target)
            }

        val rootNames = setOf("TelemetryEvent", "SpanAttribute")
        val rootSubtypes =
            allTypes.values.filter { decl ->
                decl.superTypes.any { parent ->
                    val head = parent.substringBefore('<').substringBefore('(').trim().substringAfterLast('.')
                    head in rootNames
                }
            }
        assertTrue(
            rootSubtypes.size >= 13,
            "Expected >= 13 TelemetryEvent/SpanAttribute subtypes, found: ${rootSubtypes.map { it.fqName }}",
        )

        val violations = TelemetryConsolidationDetector.findForbiddenSchemaProperties(rootSubtypes, allTypes, aliases)
        assertEquals(
            emptyList<TelemetryConsolidationDetector.SchemaViolation>(),
            violations,
            "TelemetryEvent / SpanAttribute subtypes must carry zero raw String, CharSequence, Throwable, or Any fields (ENC-1283): $violations",
        )
    }

    @Test
    fun `extended production sources obey direct logging and telemetry SDK bans`() {
        val root = ArchitectureTestSupport.repoRoot()
        val files = extendedKotlinMainFiles(root)
        assertTrue(files.isNotEmpty(), "Expected Kotlin main files in extended scan scope")

        val violations =
            files.flatMap { file ->
                val relative = ArchitectureTestSupport.normalizedPath(file.relativeTo(root).path)
                TelemetryConsolidationDetector.findDirectLoggingViolations(relative, file.readText())
            }
        assertEquals(
            emptyList<String>(),
            violations,
            "Direct logging/SDK violations found (ENC-1283):\n${violations.joinToString("\n")}",
        )
    }

    @Test
    fun `CrashBoundary is isolated from domain and infrastructure data`() {
        val root = ArchitectureTestSupport.repoRoot()
        val guardedModules = listOf("core/domain", "core/infrastructure/data")
        val sourceViolations =
            guardedModules.flatMap { moduleDir ->
                ArchitectureTestSupport
                    .moduleSourceDirs(root, moduleDir, includeTestSources = false)
                    .flatMap { dir ->
                        dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
                    }.flatMap { file ->
                        val relative = ArchitectureTestSupport.normalizedPath(file.relativeTo(root).path)
                        TelemetryConsolidationDetector.findCrashBoundaryViolations(relative, file.readText())
                    }
            }
        assertEquals(
            emptyList<String>(),
            sourceViolations,
            "CrashBoundary must not be referenced from domain or data:\n${sourceViolations.joinToString("\n")}",
        )

        val buildViolations =
            guardedModules.filter { moduleDir ->
                val buildFile = File(root, "$moduleDir/build.gradle.kts")
                buildFile.isFile && buildFile.readText().contains(""":core:crash-boundary""")
            }
        assertEquals(
            emptyList<String>(),
            buildViolations,
            "Gradle dependency on :core:crash-boundary is forbidden in: $buildViolations",
        )
    }

    // ---- Synthetic negative tests proving every loophole is caught ----

    @Test
    fun `synthetic schema detector rejects raw String, nested String, List of String, Map of String, Any, Throwable, and alias`() {
        val nestedBad =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.NestedBad",
                isValueClass = false,
                properties = listOf(TelemetryConsolidationDetector.PropertyDecl("detail", "String")),
            )
        val approvedId =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.EventId",
                isValueClass = true,
                properties = listOf(TelemetryConsolidationDetector.PropertyDecl("value", "String")),
            )
        val customException =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.CustomBoom",
                isValueClass = false,
                properties = emptyList(),
                superTypes = listOf("RuntimeException"),
            )
        val aliases =
            mapOf(
                "com.test.WireText" to TelemetryConsolidationDetector.AliasDecl("com.test.WireText", "String"),
            )
        val badEvent =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.BadEvent",
                isValueClass = false,
                properties =
                    listOf(
                        TelemetryConsolidationDetector.PropertyDecl("direct", "String"),
                        TelemetryConsolidationDetector.PropertyDecl("nested", "NestedBad"),
                        TelemetryConsolidationDetector.PropertyDecl("list", "List<String>"),
                        TelemetryConsolidationDetector.PropertyDecl("map", "Map<String, Int>"),
                        TelemetryConsolidationDetector.PropertyDecl("anyVal", "Any?"),
                        TelemetryConsolidationDetector.PropertyDecl("boom", "Throwable"),
                        TelemetryConsolidationDetector.PropertyDecl("subBoom", "CustomBoom"),
                        TelemetryConsolidationDetector.PropertyDecl("aliased", "WireText"),
                        TelemetryConsolidationDetector.PropertyDecl("okId", "EventId"),
                    ),
            )
        val allTypes =
            mapOf(
                nestedBad.fqName to nestedBad,
                approvedId.fqName to approvedId,
                customException.fqName to customException,
                badEvent.fqName to badEvent,
            )

        val violations = TelemetryConsolidationDetector.findForbiddenSchemaProperties(listOf(badEvent), allTypes, aliases)
        val paths = violations.map { it.propertyPath }.toSet()

        assertTrue("direct" in paths, "Expected direct String flagged, got: $violations")
        assertTrue("nested.detail" in paths, "Expected nested String flagged, got: $violations")
        assertTrue("list[0]" in paths, "Expected List<String> flagged, got: $violations")
        assertTrue("map[0]" in paths, "Expected Map<String, Int> flagged, got: $violations")
        assertTrue("anyVal" in paths, "Expected Any? flagged, got: $violations")
        assertTrue("boom" in paths, "Expected Throwable flagged, got: $violations")
        assertTrue("subBoom" in paths, "Expected Throwable subclass flagged, got: $violations")
        assertTrue(paths.any { it.startsWith("aliased") }, "Expected typealias String flagged, got: $violations")
        assertTrue("okId" !in paths, "Expected @JvmInline value class EventId allowed, got: $violations")
    }

    @Test
    fun `synthetic logging detector catches direct Log, FQN, typealias, jul, println, print, and printStackTrace`() {
        val sample =
            """
            import android.util.Log
            import java.util.logging.Logger
            typealias ALog = android.util.Log
            fun f(e: Throwable) {
                android.util.Log.d("T", "m")
                println("hi")
                print("hi")
                e.printStackTrace()
            }
            """.trimIndent()

        val violations = TelemetryConsolidationDetector.findDirectLoggingViolations("feature/chat/src/main/kotlin/Bad.kt", sample)
        assertTrue(violations.any { it.contains("android.util.Log reference") }, "$violations")
        assertTrue(violations.any { it.contains("android.util.Log typealias") }, "$violations")
        assertTrue(violations.any { it.contains("java.util.logging") }, "$violations")
        assertTrue(violations.any { it.contains("println()") }, "$violations")
        assertTrue(violations.any { it.contains("print()") }, "$violations")
        assertTrue(violations.any { it.contains("printStackTrace()") }, "$violations")

        val clean =
            """
            package android.print
            fun demo(printer: Any) {
                // println("commented out")
                val code = "println(\"in string\")"
                val obj = object { fun print(x: String) {} }
                obj.print(code)
            }
            """.trimIndent()
        assertEquals(
            emptyList<String>(),
            TelemetryConsolidationDetector.findDirectLoggingViolations("feature/chat/src/main/kotlin/Clean.kt", clean),
        )
    }

    @Test
    fun `synthetic CrashBoundary detector catches references in domain or data`() {
        val bad =
            """
            import com.browntowndev.enclave.core.crashboundary.CrashBoundary
            class Foo(val cb: CrashBoundary)
            """.trimIndent()
        assertTrue(
            TelemetryConsolidationDetector
                .findCrashBoundaryViolations("core/domain/src/main/kotlin/Foo.kt", bad)
                .isNotEmpty(),
        )
    }

    private fun extendedKotlinMainFiles(root: File): List<File> {
        val dirs = mutableListOf<File>()
        dirs += ArchitectureTestSupport.productionSourceDirs(root)
        listOf(
            "local-image-gen-android/src/main",
            "llama-android/src/main",
            "desktop",
            "macrobenchmark/src/main",
        ).forEach { rel ->
            val dir = File(root, rel)
            if (dir.isDirectory) {
                dirs += dir
            }
        }
        return dirs
            .flatMap { dir ->
                dir
                    .walkTopDown()
                    .onEnter { child ->
                        // Never walk vendored C++/MNN sources or build outputs.
                        child.name != "cpp" && child.name != "build" && child.name != "target"
                    }.filter { file ->
                        file.isFile &&
                            file.extension == "kt" &&
                            !ArchitectureTestSupport.normalizedPath(file.path).contains("/src/test/") &&
                            !ArchitectureTestSupport.normalizedPath(file.path).contains("/src/androidTest/")
                    }.toList()
            }.distinctBy { it.canonicalPath }
    }
}
