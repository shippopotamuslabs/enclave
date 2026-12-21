// Top-level build file where you can add configuration options common to all sub-projects/modules.
import java.util.Locale
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters

import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.cpd)
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
    id("jacoco")
}

// One permit per Test task, so modules do not test at the same time.
// -Ptest.maxConcurrentTestTasks raises the cap (CI does; it pins one fork).
// A full testDebugUnitTest filled this cgroup (memory.max 15706873856 bytes,
// about 14.63 GiB, swap 0): seven java processes summed to the limit. After
// that cap, two Robolectric workers (6.0 and 4.4 GiB RSS on a 1g heap) plus
// the Gradle daemon (4.2 GiB) still summed to the limit and the kernel killed
// a worker. Fork count below is derived from that same limit.
abstract class TestJvmBudget : BuildService<BuildServiceParameters.None>

val testMaxConcurrentTasks = run {
    val raw = findProperty("test.maxConcurrentTestTasks") as String?
    if (raw.isNullOrBlank()) {
        1
    } else {
        val parsed = raw.toIntOrNull()
        require(parsed != null && parsed >= 1) {
            "test.maxConcurrentTestTasks must be a positive integer, was '$raw'"
        }
        parsed
    }
}

val testJvmBudget = gradle.sharedServices.registerIfAbsent(
    "testJvmBudget",
    TestJvmBudget::class.java,
) {
    maxParallelUsages.set(testMaxConcurrentTasks)
}

// cgroup memory.max for this process, or MemTotal when the controller is unset.
fun memoryLimitBytes(): Long? {
    val relative = File("/proc/self/cgroup").readLines().firstOrNull()?.substringAfterLast(':')
        ?: return null
    if (relative.isEmpty()) return null
    val maxFile = File("/sys/fs/cgroup$relative/memory.max")
    if (!maxFile.isFile) return null
    val raw = maxFile.readText().trim()
    if (raw == "max") {
        val total = File("/proc/meminfo").readLines().firstOrNull { it.startsWith("MemTotal:") }
            ?: return null
        val kb = total.split(Regex("\\s+")).getOrNull(1)?.toLongOrNull() ?: return null
        return kb * 1024L
    }
    return raw.toLongOrNull()
}

val jacocoVersion = libs.versions.jacocoVersion.get()

// ENC-783: shared static-analysis scope, used by both the detekt/ktlint
// block in subprojects {} below and the CPD configuration at the bottom
// of this file, so the two analyses cover exactly the same code.
// Modules neither analysis runs on.
val excludedModules = listOf(":llama-android", ":detekt-rules")

// UniFFI-generated bindings, excluded from both analyses.
val generatedBindings = listOf("**/agent_core.kt", "**/classifier_core.kt", "**/docgen_core.kt")

// CPD source directories, relative to each subproject. This list mirrors
// detekt's default source scope (src/main + src/test, Kotlin and Java);
// any new source root a module adds must be added here for CPD to see it.
val cpdSourceDirs = listOf("src/main/kotlin", "src/main/java", "src/test/kotlin", "src/test/java")

// ENC-618: captured at root scope (like jacocoVersion above) because the
// `libs` accessor is not available on subproject receivers inside the
// `subprojects {}` block below.
val kotlinMetadataJvm = libs.kotlin.metadata.jvm

// ENC-627: hoisted for the same reason (used inside subprojects closures).
val screenshotValidationApi = libs.screenshot.validation.api
val composeUiTooling = libs.androidx.compose.ui.tooling
val customviewPoolingcontainer = libs.androidx.customview.poolingcontainer
val screenshotEngineVersion = libs.versions.screenshot.get()
val hazeArtifact = libs.haze

// ENC-1085: the one Java version for the whole repo, pinned as
// enclave.javaVersion in gradle.properties (next to enclave.ndkVersion).
// The subprojects block below applies it once: to every Android module's
// compileOptions and every pure-JVM module's toolchain, so no module
// build file spells a Java version. The providers stay lazy: a missing
// pin fails when queried, naming the property, and the map fails an
// invalid pin naming it too. AGP's CompileOptions fields are plain vars
// (not Properties), so both application points resolve the provider at
// configuration time. The test JVM launcher's JDK 25 (ENC-617) is not
// this pin.
val enclaveJavaVersion: Provider<JavaVersion> =
    providers.gradleProperty("enclave.javaVersion").map { raw ->
        require(raw.toIntOrNull() != null) {
            "enclave.javaVersion must be a plain integer Java version, was '$raw'"
        }
        JavaVersion.toVersion(raw)
    }
val enclaveJavaVersionInt: Provider<Int> =
    enclaveJavaVersion.map { it.majorVersion.toInt() }

val fileFilter = mutableListOf(
    "**/R.class",
    "**/R$*.class",
    "**/BuildConfig.*",
    "**/Manifest*.*",
    "**/*Test*.*",
    "android/**/*.*",
    "**/Lambda$*.class",
    "**/Lambda.class",
    "**/*Lambda.class",
    "**/*Lambda*.class",
    "**/*_MembersInjector.class",
    "**/Dagger*Component*.*",
    "**/*Module_*Factory.class",
    "**/*_Factory*.*",
    "**/*_Provide*Factory*.*",
    "**/*_Impl*.*",
    "**/*_Impl.class",
    "**/*_Impl$*.class",
    "**/Hilt_*.*",
    "**/*Hilt*.*",
    "**/*_HiltModules*.*",
    "**/*Extensions*.*",
    "**/*$Result.class",
    "**/*$Result$*.class",
    // Compose
    "**/*ComposableIT*.*",
    "**/*Composable*.*",
    "**/*Screen*.*",
    "**/*Content*.*",
    "**/*Preview*.*",
    "**/*Component*.*",
    "**/*Activity*.*",
    "**/*Fragment*.*",
    "**/*Adapter*.*",
    "**/*ViewHolder*.*"
)

fun String.capitalize() = replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }

// Robolectric's JUnit 5 runner downloads android-all-instrumented itself from
// repo1.maven.org. That client ignores Gradle's repository mirror, and CI
// starts a fresh JVM per :core:infrastructure:data class, so a failed fetch fails the class.
// The fetcher skips the network when the jar is already in ~/.m2, so resolve
// the sdk 34 artifact with Gradle (version matches Robolectric 4.16.1) and
// install that one file before any test JVM starts.
val robolectricAndroidAll = configurations.register("robolectricAndroidAll") {
    isCanBeResolved = true
    isCanBeConsumed = false
}
dependencies {
    add("robolectricAndroidAll", "org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
}
val installRobolectricAndroidAll = tasks.register<Copy>("installRobolectricAndroidAll") {
    from(robolectricAndroidAll)
    into(
        File(
            System.getProperty("user.home"),
            ".m2/repository/org/robolectric/android-all-instrumented/14-robolectric-10818077-i7",
        ),
    )
}

// ENC-276 (remaining half of ENC-280): mechanical module-graph gate. Fails if
// the legacy modules (:core:data, :feature:inference) reappear in
// settings.gradle.kts, if any module build file depends on them, or if a
// feature module declares an infrastructure/native dependency (features may
// depend on :core:domain, :core:application, :core:presentation:ui and
// :core:infrastructure:logging only; implementations are wired in :app).
// The root build file itself is excluded from the legacy scan because this
// task definition necessarily names the legacy modules.
val verifyModuleGraph =
    tasks.register("verifyModuleGraph") {
        group = "verification"
        description =
            "Fails if legacy modules reappear or a feature module declares an infrastructure/native dependency (ENC-276 gate)."

        val settingsFile = file("settings.gradle.kts")
        val moduleBuildFiles =
            listOf(file("app"), file("core"), file("feature"), file("llama-android"), file("local-image-gen-android"), file("detekt-rules"))
                .flatMap { dir -> dir.walkTopDown().filter { it.name == "build.gradle.kts" && !it.path.contains("/build/") }.toList() }

        inputs.file(settingsFile)
        inputs.files(moduleBuildFiles)

        doLast {
            val legacyModules = listOf(":core:data", ":feature:inference")
            val nativeLibraries = listOf(":llama-android", ":local-image-gen-android")
            val violations = mutableListOf<String>()

            val settingsText = settingsFile.readText()
            for (legacy in legacyModules) {
                if (Regex("""include\(\s*"$legacy"\s*\)""").containsMatchIn(settingsText)) {
                    violations.add("settings.gradle.kts re-includes legacy module $legacy (ENC-276)")
                }
            }

            val infrastructureDep = Regex("""project\(\s*":core:infrastructure:([A-Za-z0-9_-]+)"\s*\)""")
            for (buildFile in moduleBuildFiles) {
                val text = buildFile.readText()
                for (legacy in legacyModules) {
                    if (text.contains(""""$legacy"""")) {
                        violations.add("${buildFile.path} depends on legacy module $legacy (ENC-276)")
                    }
                }
                val isFeatureBuild = buildFile.path.contains("${File.separator}feature${File.separator}")
                if (isFeatureBuild) {
                    infrastructureDep.findAll(text).forEach { match ->
                        val submodule = match.groupValues[1]
                        if (submodule != "logging") {
                            violations.add(
                                "${buildFile.path} is a feature module but depends on :core:infrastructure:$submodule; " +
                                    "feature modules may depend on :core:infrastructure:logging only (ENC-276)",
                            )
                        }
                    }
                    for (native in nativeLibraries) {
                        if (text.contains(""""$native"""")) {
                            violations.add(
                                "${buildFile.path} is a feature module but depends on native library $native; " +
                                    "only :core:infrastructure:inference may depend on it (ENC-276)",
                            )
                        }
                    }
                }
            }

            if (violations.isNotEmpty()) {
                throw GradleException(
                    "Module graph violations (ENC-276 gate, see contracts/ARCHITECTURE_RULES.md section 1.1):\n" +
                        violations.joinToString("\n") { "- $it" },
                )
            }
            logger.lifecycle("verifyModuleGraph: OK (no legacy modules, no feature -> infrastructure/native edges)")
        }
    }


// ENC-403: classes that carry @Tag("slow"). JUnit 4 classes keep the
// annotation, but the Vintage engine does not filter on it, so those class
// names are listed separately.
data class SlowTestSelection(
    val tagged: List<String>,
    val junit4: List<String>,
) : java.io.Serializable

abstract class SlowTestClasses : ValueSource<SlowTestSelection, SlowTestClasses.Parameters> {
    interface Parameters : ValueSourceParameters {
        val sources: ConfigurableFileCollection
    }

    override fun obtain(): SlowTestSelection {
        val packagePattern = Regex("""^package ([\w.]+)""")
        val classPattern = Regex("""^(?:(?:internal|open|abstract|data) )*class (\w+)""")
        val tagged = mutableListOf<String>()
        val junit4 = mutableListOf<String>()
        parameters.sources.files.filter { it.isFile }.forEach { file ->
            val lines = file.readLines()
            if (lines.none { it.startsWith("@Tag(\"slow\")") }) return@forEach
            val pkg = lines.firstNotNullOfOrNull { line ->
                packagePattern.find(line)?.groupValues?.get(1)
            } ?: return@forEach
            val className = lines.firstNotNullOfOrNull { line ->
                classPattern.find(line)?.groupValues?.get(1)
            } ?: return@forEach
            val fqn = "$pkg.$className"
            tagged += fqn
            val vintage = lines.any {
                it.startsWith("import org.junit.Test") || it.startsWith("@RunWith(")
            }
            val jupiter = lines.any { it.startsWith("import org.junit.jupiter.api.Test") }
            if (vintage && !jupiter) junit4 += fqn
        }
        return SlowTestSelection(tagged.sorted(), junit4.sorted())
    }
}

subprojects {
    apply(plugin = "jacoco")

    jacoco {
        toolVersion = jacocoVersion
    }

    // ENC-618: Hilt 2.61's dagger-compiler brings kotlin-metadata-jvm
    // 2.3.21, which cannot read Kotlin 2.5 @Metadata. Force the metadata
    // reader to track the Kotlin version (google/dagger#5415).
    configurations.configureEach {
        resolutionStrategy.force(kotlinMetadataJvm)
    }

    // ENC-402: plain test runs do not attach the JaCoCo agent. Opt in with
    // -Pcoverage (or -Pcoverage=true) or by requesting a jacoco* report task,
    // which depends on the test task and needs the execution data.
    // CI does not request a report and does not pass -Pcoverage.
    val coverageProperty = findProperty("coverage") as String?
    val coverageEnabled = gradle.startParameter.taskNames.any { taskName ->
        taskName.contains("jacoco", ignoreCase = true)
    } || (coverageProperty != null && !coverageProperty.equals("false", ignoreCase = true))

    // ENC-626: legacy standalone-plugin wiring removed (ENC-624 programme
    // complete); the AGP test-suite block below is the only wiring.

    // ENC-624: AGP test-suite screenshot wiring (replaces the deprecated
    // standalone plugin in ENC-626). Opt-in = src/screenshotTest source
    // set present. afterEvaluate because hasPlugin is only definitive
    // once the module's plugins block has run.
    afterEvaluate {
        if (projectDir.resolve("src/screenshotTest").isDirectory) {
            // ENC-625: replicate the legacy screenshotTestImplementation
            // additions per module (suites do not inherit them): own
            // testFixtures only where the module declares them (core:ui),
            // the :core:presentation:ui harness where screenshot tests import it, and
            // haze where screenshot tests referenced it directly.
            val hasOwnTestFixtures = projectDir.resolve("src/testFixtures").isDirectory
            val ownTestFixtures = if (hasOwnTestFixtures) dependencies.testFixtures(this) else null
            val usesCoreUiHarness =
                project.path in setOf(
                    ":feature:chat",
                    ":feature:history",
                    ":feature:onboarding",
                    ":feature:settings",
                    ":feature:studio",
                )
            val coreUiTestFixtures =
                if (usesCoreUiHarness) dependencies.testFixtures(project(":core:presentation:ui")) else null
            val usesHazeDirectly = project.path in setOf(":feature:chat", ":feature:download")
            // ENC-977: screenshot probes referencing the shared
            // :core:support:testing fixtures (e.g. LongSystemPromptFixture).
            val usesSupportTesting =
                project.path in setOf(":core:presentation:ui", ":feature:settings")
            val supportTesting =
                if (usesSupportTesting) dependencies.create(project(":core:support:testing")) else null
            val createSuite: (com.android.build.api.dsl.TestOptions) -> Unit = { testOptions ->
                testOptions.screenshotTests.create("screenshotTest") {
                    engineVersion = screenshotEngineVersion
                    targetVariants.add("debug")
                    dependencies {
                        implementation(screenshotValidationApi)
                        implementation(composeUiTooling)
                        implementation(customviewPoolingcontainer)
                        if (ownTestFixtures != null) implementation(ownTestFixtures)
                        if (coreUiTestFixtures != null) implementation(coreUiTestFixtures)
                        if (usesHazeDirectly) implementation(hazeArtifact)
                        if (supportTesting != null) implementation(supportTesting)
                        // ENC-627: AGP suites do not put android-variant R
                        // jars on the host classpath (layoutlib dies on
                        // poolingcontainer.R$id otherwise); feed the linked
                        // R closure for the screenshot variant explicitly.
                        implementation(
                            files(
                                "build/intermediates/compile_and_runtime_r_class_jar/debugScreenshotTest/processDebugScreenshotTestResources/R.jar",
                            ),
                        )
                    }
                }
            }
            if (plugins.hasPlugin("com.android.application")) {
                extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
                    createSuite(testOptions)
                }
            } else if (plugins.hasPlugin("com.android.library")) {
                extensions.configure<com.android.build.api.dsl.LibraryExtension> {
                    createSuite(testOptions)
                }
            }
            // ENC-626: the fed R.jar is generated by the screenshot variant's
            // resource processing; file deps carry no task edge, so wire it
            // explicitly or fresh builds race the jar's existence.
            tasks.matching { it.name.startsWith("compileDebugScreenshotTest") }.configureEach {
                dependsOn("processDebugScreenshotTestResources")
            }
        }
    }

    // ENC-399: forkEvery stays at Gradle's default (0) so a fork reuses one
    // JVM. -Ptest.maxParallelForks overrides the count (CI pins 1).
    // -Ptest.maxHeapSize overrides the heap (CI keeps 3g).
    // Without an override, fork count is how many 10 GiB workers fit beside a
    // 4 GiB daemon inside the cgroup. One :core:infrastructure:data fork with -Xmx1g peaked
    // at 9.6 GiB RSS (anon; the Java heap stayed inside 1g, metaspace used
    // grew past 3.7 GiB). On this 14.63 GiB limit that is 1 fork. A larger
    // limit keeps up to processors/2.
    val testMaxParallelForks = run {
        val raw = findProperty("test.maxParallelForks") as String?
        if (raw.isNullOrBlank()) {
            val byCpu = maxOf(1, Runtime.getRuntime().availableProcessors() / 2)
            val limit = memoryLimitBytes()
            if (limit == null) {
                byCpu
            } else {
                val perWorker = 10L * 1024 * 1024 * 1024
                val daemonReserve = 4L * 1024 * 1024 * 1024
                ((limit - daemonReserve) / perWorker).toInt().coerceIn(1, byCpu)
            }
        } else {
            val parsed = raw.toIntOrNull()
            require(parsed != null && parsed >= 1) {
                "test.maxParallelForks must be a positive integer, was '$raw'"
            }
            parsed
        }
    }
    // Heap measured on a 4-core/16GB machine against :core:infrastructure:data:testDebugUnitTest:
    // 512m dies with Java heap space on one fork; 2g x two forks is SIGKILL'd
    // (exit 137) because each Robolectric fork holds several GB of native RSS.
    // 1g x two forks finishes the suite.
    val testMaxHeapSize = (findProperty("test.maxHeapSize") as String?)
        ?.takeIf { it.isNotBlank() }
        ?: "1g"

    // ENC-403: testFast* excludes @Tag("slow"); testSlow* runs only those
    // classes. The unfiltered testDebugUnitTest task is the full suite
    // (local runs and the nightly workflow).
    val slowTestClasses: Provider<SlowTestSelection> = providers.of(SlowTestClasses::class.java) {
        parameters.sources.from(
            fileTree("src/test/kotlin") { include("**/*.kt") },
        )
        parameters.sources.from(
            fileTree("src/test/java") { include("**/*.java") },
        )
    }

    fun Project.wireLaneFromBase(baseName: String, laneName: String) {
        // The base task's classpath is still empty while the lane is registered.
        // Copy it after every project, including AGP, has finished configuring.
        gradle.projectsEvaluated {
            val base = tasks.named(baseName, Test::class.java).get()
            tasks.named(laneName, Test::class.java).configure {
                testClassesDirs = base.testClassesDirs
                classpath = base.classpath
                dependsOn(base.dependsOn)
                // AGP adds --add-opens and java.awt.headless on the tasks it
                // creates. Copy a snapshot so the base task's own list is not
                // mutated. Without the opens, Robolectric's AndroidInterceptors
                // fail on JDK 21.
                jvmArgs = base.jvmArgs.toList()
                systemProperties(base.systemProperties.toMap())
            }
        }
    }

    fun Project.registerTestLane(
        baseName: String,
        lane: String,
        slowClasses: Provider<SlowTestSelection>,
    ) {
        val laneName = if (baseName == "test") {
            "test$lane"
        } else {
            baseName.replaceFirst("test", "test$lane")
        }
        if (tasks.names.contains(laneName)) return
        val selection = slowClasses.get()
        tasks.register<Test>(laneName) {
            group = "verification"
            description = if (lane == "Fast") {
                "Unit tests without the JUnit tag slow (ENC-403)."
            } else {
                "Unit tests tagged slow (ENC-403)."
            }
            useJUnitPlatform {
                if (lane == "Fast") {
                    excludeTags("slow")
                } else {
                    includeTags("slow")
                }
            }
            filter.isFailOnNoMatchingTests = false
            inputs.property("enc403.slowClasses", selection.tagged)
            // Vintage does not honor @Tag. A long includeTestsMatching list
            // also stalls the Robolectric worker, so JUnit 5 selection is the
            // tag and only the JUnit 4 classes are named.
            if (lane == "Fast") {
                selection.junit4.forEach { className -> filter.excludeTestsMatching(className) }
            }
        }
        wireLaneFromBase(baseName, laneName)
        if (lane == "Slow" && selection.junit4.isNotEmpty()) {
            val legacyName = if (baseName == "test") {
                "testSlowJUnit4"
            } else {
                baseName.replaceFirst("test", "testSlowJUnit4")
            }
            tasks.register<Test>(legacyName) {
                group = "verification"
                description = "JUnit 4 unit tests tagged slow (ENC-403)."
                useJUnitPlatform()
                filter.isFailOnNoMatchingTests = false
                selection.junit4.forEach { className -> filter.includeTestsMatching(className) }
            }
            tasks.named(laneName).configure { dependsOn(legacyName) }
            wireLaneFromBase(baseName, legacyName)
        }
    }

    tasks.withType<Test> {
        maxParallelForks = testMaxParallelForks
        maxHeapSize = testMaxHeapSize
        usesService(testJvmBudget)
        // AGP 9.5 replaces unit-test classpath jars with index-only stubs
        // (META-INF/INDEX.LIST only). On JDK 17, URLClassPath follows such an
        // index to the stub itself and throws InvalidJarIndexError during
        // Robolectric discovery; JDK 21 does not. LiteRTLM 0.20.x classes are
        // Java 25 bytecode (major 69), which a JDK 21 test JVM cannot load,
        // so run tests on a JDK 25 toolchain instead (ENC-617).
        javaLauncher.set(
            this.project.extensions.getByType(JavaToolchainService::class.java).launcherFor {
                languageVersion.set(JavaLanguageVersion.of(25))
            },
        )
        // JDK 24+ restricts System.load (JEP 472); Robolectric's native
        // runtime loads that way and warns without native access for unnamed
        // modules (robolectric#11470, fixed in 4.19-beta-1).
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        dependsOn(installRobolectricAndroidAll)
        configure<JacocoTaskExtension> {
            isEnabled = coverageEnabled
            isIncludeNoLocationClasses = true
            excludes = listOf("jdk.internal.*")
        }
        // Robolectric resolves its android-all runtime at test time through its
        // own Maven resolver, ignoring Gradle's repositories. Point it at the
        // same Google Maven Central mirror ENC-404 configured for the build so
        // test runs stop failing on Maven Central 429s from shared CI egress.
        systemProperty("robolectric.dependency.repo.id", "google-maven-central")
        systemProperty(
            "robolectric.dependency.repo.url",
            "https://maven-central.storage-download.googleapis.com/maven2",
        )
        // Register when the Android/JVM plugin adds the base task. afterEvaluate
        // on this block runs before that plugin creates the task.
        val splitThisTask = name == "testDebugUnitTest" ||
            (
                name == "test" &&
                    !plugins.hasPlugin("com.android.library") &&
                    !plugins.hasPlugin("com.android.application")
                )
        if (splitThisTask) {
            registerTestLane(name, "Fast", slowTestClasses)
            registerTestLane(name, "Slow", slowTestClasses)
        }
    }

    fun Project.registerJacocoReport(variantName: String) {
        val testTaskName = "test${variantName.capitalize()}UnitTest"
        val reportTaskName = "jacoco${variantName.capitalize()}Report"

        tasks.register<JacocoReport>(reportTaskName) {
            dependsOn(testTaskName)
            group = "Reporting"
            description = "Generate Jacoco coverage reports for the $variantName variant."

            reports {
                xml.required.set(true)
                html.required.set(true)
            }

            val buildDir = layout.buildDirectory.get().asFile
            
            val asmClassesDir = "$buildDir/intermediates/classes/$variantName/transform${variantName.capitalize()}ClassesWithAsm/dirs"
            val classesDir = if (file(asmClassesDir).exists()) {
                fileTree(asmClassesDir) { exclude(fileFilter) }
            } else {
                val javaClasses = fileTree("$buildDir/intermediates/javac/$variantName/classes") {
                    exclude(fileFilter)
                }
                val kotlinClasses = fileTree("$buildDir/tmp/kotlin-classes/$variantName") {
                    exclude(fileFilter)
                }
                val builtInKotlinClasses = fileTree("$buildDir/intermediates/built_in_kotlinc/$variantName/compile${variantName.capitalize()}Kotlin/classes") {
                    exclude(fileFilter)
                }
                files(javaClasses, kotlinClasses, builtInKotlinClasses)
            }

            classDirectories.setFrom(classesDir)

            sourceDirectories.setFrom(files(
                "$projectDir/src/main/java",
                "$projectDir/src/main/kotlin"
            ))

            executionData.setFrom(files(
                file("$buildDir/jacoco/${testTaskName}.exec"),
                file("$buildDir/outputs/unit_test_code_coverage/${variantName}UnitTest/${testTaskName}.exec")
            ))
        }
    }

    plugins.withId("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> {
            // ENC-1085: the one Java version pin (enclave.javaVersion).
            compileOptions {
                sourceCompatibility = enclaveJavaVersion.get()
                targetCompatibility = enclaveJavaVersion.get()
            }
            buildTypes {
                getByName("debug") {
                    enableUnitTestCoverage = coverageEnabled
                }
            }
        }
        extensions.configure<com.android.build.api.variant.LibraryAndroidComponentsExtension> {
            onVariants { variant ->
                registerJacocoReport(variant.name)
            }
        }
    }

    plugins.withId("com.android.application") {
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
            // ENC-1085: the one Java version pin (enclave.javaVersion).
            compileOptions {
                sourceCompatibility = enclaveJavaVersion.get()
                targetCompatibility = enclaveJavaVersion.get()
            }
            buildTypes {
                getByName("debug") {
                    enableUnitTestCoverage = coverageEnabled
                }
            }
        }
        extensions.configure<com.android.build.api.variant.ApplicationAndroidComponentsExtension> {
            onVariants { variant ->
                registerJacocoReport(variant.name)
            }
        }
    }

    // Centralized Linting and Static Analysis
    if (path !in excludedModules) {
        apply(plugin = "org.jlleitschuh.gradle.ktlint")
        apply(plugin = "io.gitlab.arturbosch.detekt")

        configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
            android.set(true)
            ignoreFailures.set(true)
            reporters {
                reporter(org.jlleitschuh.gradle.ktlint.reporter.ReporterType.PLAIN)
                reporter(org.jlleitschuh.gradle.ktlint.reporter.ReporterType.CHECKSTYLE)
            }
        }

        configure<io.gitlab.arturbosch.detekt.extensions.DetektExtension> {
            config.setFrom("$rootDir/config/detekt/detekt.yml")
            buildUponDefaultConfig = true
            allRules = false
            ignoreFailures = false
        }

        dependencies {
            add("detektPlugins", rootProject.project(":detekt-rules"))
        }

        tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach {
            generatedBindings.forEach { exclude(it) }
        }

        tasks.matching { it.name.startsWith("assemble") }.configureEach {
            dependsOn("detekt")
        }
    }

    plugins.withId("com.android.application") {
        tasks.matching { it.name.startsWith("assemble") }.configureEach {
            dependsOn(
                rootProject.subprojects
                    .filter { sub -> sub.path !in excludedModules && sub.tasks.findByName("detekt") != null }
                    .map { "${it.path}:detekt" },
            )
        }
    }

    plugins.withId("org.jetbrains.kotlin.jvm") {
        // ENC-1085: the one Java version pin (enclave.javaVersion), applied
        // as the toolchain so the Java and Kotlin compilers both target it.
        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
            jvmToolchain(enclaveJavaVersionInt.get())
        }
        // The Jacoco plugin already creates jacocoTestReport for plain JVM modules
        // (e.g. :detekt-rules); only register it where it does not exist yet.
        if (tasks.findByName("jacocoTestReport") == null) {
            tasks.register<JacocoReport>("jacocoTestReport") {
            dependsOn("test")
            group = "Reporting"
            description = "Generate Jacoco coverage reports for the test task."

            reports {
                xml.required.set(true)
                html.required.set(true)
            }

            val buildDir = layout.buildDirectory.get().asFile

            classDirectories.setFrom(files(
                fileTree("$buildDir/classes/kotlin/main") {
                    exclude(fileFilter)
                }
            ))

            sourceDirectories.setFrom(files(
                "$projectDir/src/main/kotlin"
            ))

            executionData.setFrom(file("$buildDir/jacoco/test.exec"))
            }
        }
    }
}




// ENC-783: PMD CPD cross-file clone detection. One root-level run over
// every subproject's Kotlin sources, so clones that span modules are
// found (a per-module run cannot see them).
// Advisory only: ignoreFailures stays true here (and the CI job is
// continue-on-error) until the existing clones this surfaces are
// drained; gating on new duplication is a later step, not this ticket.
// Source scope mirrors detekt: the subprojects block above sets no
// detekt source override, so detekt's defaults (src/main + src/test)
// apply, minus the two modules detekt/ktlint exclude there.
// toolVersion lives on the plugin extension, not the Cpd task.
configure<de.aaschmid.gradle.plugins.cpd.CpdExtension> {
    toolVersion = libs.versions.pmd.get()
}

tasks.withType<de.aaschmid.gradle.plugins.cpd.Cpd>().configureEach {
    language = "kotlin"
    minimumTokenCount = 70
    ignoreFailures = true
    reports {
        xml.required.set(true)
        text.required.set(true)
    }
    exclude(
        // Generated build trees.
        "**/build/**",
        // @Preview-only code lives in dedicated *Preview*.kt files in this
        // repo. CPD has no content-based exclusion, so @Preview functions
        // inside mixed files are still analyzed.
        "**/*Preview*.kt",
    )
    // UniFFI-generated bindings (the same files detekt excludes).
    generatedBindings.forEach { exclude(it) }
}

// Pin the source set only after every subproject has been evaluated:
// the plugin otherwise collects Java source sets lazily as subprojects
// are configured, which misses the Android modules' Kotlin directories.
gradle.projectsEvaluated {
    tasks.named("cpdCheck", de.aaschmid.gradle.plugins.cpd.Cpd::class.java).configure {
        setSource(
            files(
                subprojects
                    .filter { it.path !in excludedModules }
                    .flatMap { sub ->
                        cpdSourceDirs.map { sub.file(it) }
                    },
            ),
        )
    }
}
