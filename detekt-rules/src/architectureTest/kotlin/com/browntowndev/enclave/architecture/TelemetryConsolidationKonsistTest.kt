package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoInterfaceDeclaration
import com.lemonappdev.konsist.api.declaration.KoObjectDeclaration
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
        val allInterfaces = domainScope.interfaces(includeNested = true)

        val allTypes: Map<String, TelemetryConsolidationDetector.TypeDecl> =
            buildMap {
                allClasses.forEach { decl: KoClassDeclaration ->
                    val fqName = decl.fullyQualifiedName ?: decl.name
                    val kind =
                        when {
                            decl.hasModifier(KoModifier.VALUE) -> TelemetryConsolidationDetector.TypeKind.VALUE_CLASS
                            decl.hasModifier(KoModifier.ENUM) -> TelemetryConsolidationDetector.TypeKind.ENUM_CLASS
                            else -> TelemetryConsolidationDetector.TypeKind.CLASS
                        }
                    val ctorProps =
                        decl.primaryConstructor?.parameters?.map { param ->
                            TelemetryConsolidationDetector.PropertyDecl(param.name, param.type.text)
                        }.orEmpty()
                    val bodyProps =
                        decl.properties(includeNested = false).map { prop ->
                            TelemetryConsolidationDetector.PropertyDecl(prop.name, prop.type?.text)
                        }
                    val fileImports = ArchitectureTestSupport.cachedFileImports(decl.containingFile).localNameToFqName
                    put(
                        fqName,
                        TelemetryConsolidationDetector.TypeDecl(
                            fqName = fqName,
                            kind = kind,
                            properties = (ctorProps + bodyProps).distinctBy { it.name },
                            superTypes = decl.parents().map { it.text },
                            packageName = decl.containingFile.packagee?.name.orEmpty(),
                            imports = fileImports,
                        ),
                    )
                }
                allObjects.forEach { decl: KoObjectDeclaration ->
                    val fqName = decl.fullyQualifiedName ?: decl.name
                    val props =
                        decl.properties(includeNested = false).map { prop ->
                            TelemetryConsolidationDetector.PropertyDecl(prop.name, prop.type?.text)
                        }
                    val fileImports = ArchitectureTestSupport.cachedFileImports(decl.containingFile).localNameToFqName
                    put(
                        fqName,
                        TelemetryConsolidationDetector.TypeDecl(
                            fqName = fqName,
                            kind = TelemetryConsolidationDetector.TypeKind.OBJECT,
                            properties = props,
                            superTypes = decl.parents().map { it.text },
                            packageName = decl.containingFile.packagee?.name.orEmpty(),
                            imports = fileImports,
                        ),
                    )
                }
                allInterfaces.forEach { decl: KoInterfaceDeclaration ->
                    val fqName = decl.fullyQualifiedName ?: decl.name
                    val props =
                        decl.properties(includeNested = false).map { prop ->
                            TelemetryConsolidationDetector.PropertyDecl(prop.name, prop.type?.text)
                        }
                    val fileImports = ArchitectureTestSupport.cachedFileImports(decl.containingFile).localNameToFqName
                    put(
                        fqName,
                        TelemetryConsolidationDetector.TypeDecl(
                            fqName = fqName,
                            kind = TelemetryConsolidationDetector.TypeKind.INTERFACE,
                            properties = props,
                            superTypes = decl.parents().map { it.text },
                            packageName = decl.containingFile.packagee?.name.orEmpty(),
                            imports = fileImports,
                        ),
                    )
                }
            }

        val aliases: Map<String, TelemetryConsolidationDetector.AliasDecl> =
            domainScope.typeAliases.associate { alias ->
                val pkg = alias.containingFile.packagee?.name.orEmpty()
                val fqName = alias.fullyQualifiedName ?: if (pkg.isEmpty()) alias.name else "$pkg.${alias.name}"
                val target = ArchitectureTestSupport.extractTypeAliasTargetText(alias.text).orEmpty()
                val fileImports = ArchitectureTestSupport.cachedFileImports(alias.containingFile).localNameToFqName
                fqName to TelemetryConsolidationDetector.AliasDecl(fqName, target, pkg, fileImports)
            }

        val rootFqNames =
            setOf(
                "com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent",
                "com.browntowndev.enclave.domain.model.telemetry.SpanAttribute",
            )
        val rootSubtypes = TelemetryConsolidationDetector.findTransitiveSubtypes(rootFqNames, allTypes)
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
    fun `synthetic schema detector rejects every loophole including indirect subtypes, variance, interfaces, bad value classes, and generic aliases`() {
        val nestedBad =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.NestedBad",
                properties = listOf(TelemetryConsolidationDetector.PropertyDecl("detail", "String")),
            )
        val approvedId =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.EventId",
                kind = TelemetryConsolidationDetector.TypeKind.VALUE_CLASS,
                properties = listOf(TelemetryConsolidationDetector.PropertyDecl("value", "String")),
            )
        val badValueAny =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.BadValueAny",
                kind = TelemetryConsolidationDetector.TypeKind.VALUE_CLASS,
                properties = listOf(TelemetryConsolidationDetector.PropertyDecl("value", "Any")),
            )
        val badValueThrowable =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.BadValueThrowable",
                kind = TelemetryConsolidationDetector.TypeKind.VALUE_CLASS,
                properties = listOf(TelemetryConsolidationDetector.PropertyDecl("value", "Throwable")),
            )
        val payloadInterface =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.PayloadContract",
                kind = TelemetryConsolidationDetector.TypeKind.INTERFACE,
                properties = emptyList(),
            )
        val badInterfaceImpl =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.BadPayloadImpl",
                properties = listOf(TelemetryConsolidationDetector.PropertyDecl("raw", "String")),
                superTypes = listOf("com.test.PayloadContract"),
            )
        val intermediateEvent =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.FeatureEvent",
                kind = TelemetryConsolidationDetector.TypeKind.INTERFACE,
                superTypes = listOf("com.test.TelemetryEvent"),
            )
        val indirectEvent =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.IndirectBadEvent",
                properties = listOf(TelemetryConsolidationDetector.PropertyDecl("leaked", "String")),
                superTypes = listOf("com.test.FeatureEvent"),
            )
        val customException =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.CustomBoom",
                superTypes = listOf("RuntimeException"),
            )
        val genericBox =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.Box",
                properties = listOf(TelemetryConsolidationDetector.PropertyDecl("item", "Int")),
            )
        val aliases =
            mapOf(
                "com.test.WireText" to TelemetryConsolidationDetector.AliasDecl("com.test.WireText", "String"),
                "com.test.BoxAlias" to TelemetryConsolidationDetector.AliasDecl("com.test.BoxAlias", "com.test.Box<T>"),
            )
        val badEvent =
            TelemetryConsolidationDetector.TypeDecl(
                fqName = "com.test.BadEvent",
                superTypes = listOf("com.test.TelemetryEvent"),
                properties =
                    listOf(
                        TelemetryConsolidationDetector.PropertyDecl("direct", "String"),
                        TelemetryConsolidationDetector.PropertyDecl("nested", "com.test.NestedBad"),
                        TelemetryConsolidationDetector.PropertyDecl("list", "List<String>"),
                        TelemetryConsolidationDetector.PropertyDecl("listOut", "List<out String>"),
                        TelemetryConsolidationDetector.PropertyDecl("listStar", "List<*>"),
                        TelemetryConsolidationDetector.PropertyDecl("map", "Map<String, Int>"),
                        TelemetryConsolidationDetector.PropertyDecl("anyVal", "Any?"),
                        TelemetryConsolidationDetector.PropertyDecl("boom", "Throwable"),
                        TelemetryConsolidationDetector.PropertyDecl("subBoom", "com.test.CustomBoom"),
                        TelemetryConsolidationDetector.PropertyDecl("aliased", "com.test.WireText"),
                        TelemetryConsolidationDetector.PropertyDecl("genericAliased", "com.test.BoxAlias<String>"),
                        TelemetryConsolidationDetector.PropertyDecl("builder", "StringBuilder"),
                        TelemetryConsolidationDetector.PropertyDecl("iface", "com.test.PayloadContract"),
                        TelemetryConsolidationDetector.PropertyDecl("badValAny", "com.test.BadValueAny"),
                        TelemetryConsolidationDetector.PropertyDecl("badValThr", "com.test.BadValueThrowable"),
                        TelemetryConsolidationDetector.PropertyDecl("inferred", null),
                        TelemetryConsolidationDetector.PropertyDecl("okId", "com.test.EventId"),
                    ),
            )
        val allTypes =
            listOf(
                nestedBad,
                approvedId,
                badValueAny,
                badValueThrowable,
                payloadInterface,
                badInterfaceImpl,
                intermediateEvent,
                indirectEvent,
                customException,
                genericBox,
                badEvent,
            ).associateBy { it.fqName }

        val subtypes = TelemetryConsolidationDetector.findTransitiveSubtypes(setOf("com.test.TelemetryEvent"), allTypes)
        assertTrue(subtypes.any { it.fqName == "com.test.IndirectBadEvent" }, "Expected indirect subtype discovered")

        val violations = TelemetryConsolidationDetector.findForbiddenSchemaProperties(subtypes, allTypes, aliases)
        val paths = violations.map { "${it.ownerType}#${it.propertyPath}" }.toSet()

        assertTrue("com.test.BadEvent#direct" in paths, "$violations")
        assertTrue("com.test.BadEvent#nested.detail" in paths, "$violations")
        assertTrue("com.test.BadEvent#list[0]" in paths, "$violations")
        assertTrue("com.test.BadEvent#listOut[0]" in paths, "$violations")
        assertTrue("com.test.BadEvent#listStar[0]" in paths, "$violations")
        assertTrue("com.test.BadEvent#map[0]" in paths, "$violations")
        assertTrue("com.test.BadEvent#anyVal" in paths, "$violations")
        assertTrue("com.test.BadEvent#boom" in paths, "$violations")
        assertTrue("com.test.BadEvent#subBoom" in paths, "$violations")
        assertTrue(paths.any { it.startsWith("com.test.BadEvent#aliased") }, "$violations")
        assertTrue("com.test.BadEvent#genericAliased[0]" in paths, "$violations")
        assertTrue("com.test.BadEvent#builder" in paths, "$violations")
        assertTrue("com.test.BadEvent#iface<com.test.BadPayloadImpl>.raw" in paths, "$violations")
        assertTrue("com.test.BadEvent#badValAny" in paths, "$violations")
        assertTrue("com.test.BadEvent#badValThr" in paths, "$violations")
        assertTrue("com.test.BadEvent#inferred" in paths, "$violations")
        assertTrue("com.test.IndirectBadEvent#leaked" in paths, "$violations")
        assertTrue("com.test.BadEvent#okId" !in paths, "$violations")
    }

    @Test
    fun `synthetic logging detector catches wildcard, kotlin_io, System_out, Log, FQN, typealias, jul, println, print, and printStackTrace`() {
        val sample =
            """
            import android.util.*
            import android.util.Log
            import java.util.logging.Logger
            typealias ALog = android.util.Log
            fun f(e: Throwable) {
                android.util.Log.d("T", "m")
                println("hi")
                print("hi")
                kotlin.io.println("hi")
                System.out.println("hi")
                e.printStackTrace()
            }
            """.trimIndent()

        val violations = TelemetryConsolidationDetector.findDirectLoggingViolations("feature/chat/src/main/kotlin/Bad.kt", sample)
        assertTrue(violations.any { it.contains("android.util.Log reference") }, "$violations")
        assertTrue(violations.any { it.contains("import android.util.*") }, "$violations")
        assertTrue(violations.any { it.contains("android.util.Log typealias") }, "$violations")
        assertTrue(violations.any { it.contains("java.util.logging") }, "$violations")
        assertTrue(violations.any { it.contains("kotlin.io print/println") }, "$violations")
        assertTrue(violations.any { it.contains("System.(out|err) print/println") }, "$violations")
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
