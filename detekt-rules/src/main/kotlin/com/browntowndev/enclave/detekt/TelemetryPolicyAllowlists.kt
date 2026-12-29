package com.browntowndev.enclave.detekt

/**
 * Single source of truth for telemetry/logging allowlists and forbidden-import
 * prefixes shared between Detekt rules and Konsist architecture tests (ENC-1283).
 */
internal object TelemetryPolicyAllowlists {
    const val ANDROID_LOG = "android.util.Log"
    const val CRASHLYTICS_PREFIX = "com.google.firebase.crashlytics"
    const val OTEL_PREFIX = "io.opentelemetry"
    const val JAVA_UTIL_LOGGING_PREFIX = "java.util.logging"
    const val DEBUG_LOG_FQN = "com.browntowndev.enclave.core.support.debuglog.DebugLog"
    const val TELEMETRY_FACADE_FQN = "com.browntowndev.enclave.application.telemetry.Telemetry"
    const val CRASH_BOUNDARY_PREFIX = "com.browntowndev.enclave.core.crashboundary"
    const val CRASH_BOUNDARY_NAME = "CrashBoundary"

    /**
     * `DebugLog.kt` is the sole permanent zero-DI local Logcat sink.
     * Zero temporary sites remain (ENC-1290): every other main source
     * must log through `DebugLog`.
     */
    val ANDROID_LOG_ALLOWED_SUFFIXES: List<String> =
        listOf(
            "/core/support/debuglog/src/main/kotlin/com/browntowndev/enclave/core/support/debuglog/DebugLog.kt",
        )

    val CRASHLYTICS_ALLOWED_SUFFIXES: List<String> =
        listOf(
            "/app/src/main/kotlin/com/browntowndev/enclave/app/telemetry/CrashBoundaryImpl.kt",
        )

    val OTEL_ALLOWED_SUFFIXES: List<String> =
        listOf(
            "/core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/remote/telemetry/OtelTelemetryEmitter.kt",
            "/app/src/main/kotlin/com/browntowndev/enclave/app/telemetry/OtelSdkInitializer.kt",
        )

    val FORBIDDEN_PORT_EXEMPT_PORTS: Set<String> =
        setOf(
            "ModelDownloadOrchestratorPort",
        )

    val COMMON_FORBIDDEN_INNER_IMPORT_SUFFIXES: Set<String> =
        setOf(
            ".DebugLog",
        )

    val COMMON_FORBIDDEN_INNER_IMPORT_PREFIXES: Set<String> =
        setOf(
            ANDROID_LOG,
            "timber.",
            "org.slf4j",
            OTEL_PREFIX,
            CRASHLYTICS_PREFIX,
            JAVA_UTIL_LOGGING_PREFIX,
        )

    val DOMAIN_FORBIDDEN_IMPORT_SUFFIXES: Set<String> =
        COMMON_FORBIDDEN_INNER_IMPORT_SUFFIXES + ".Telemetry"

    val APPLICATION_FORBIDDEN_IMPORT_SUFFIXES: Set<String> =
        COMMON_FORBIDDEN_INNER_IMPORT_SUFFIXES

    fun isAndroidLogAllowed(path: String): Boolean {
        val normalized = normalizeForSuffixMatch(path)
        return ANDROID_LOG_ALLOWED_SUFFIXES.any { suffix -> normalized.endsWith(suffix, ignoreCase = true) }
    }

    fun isCrashlyticsAllowed(path: String): Boolean {
        val normalized = normalizeForSuffixMatch(path)
        return CRASHLYTICS_ALLOWED_SUFFIXES.any { suffix -> normalized.endsWith(suffix, ignoreCase = true) }
    }

    fun isOtelAllowed(path: String): Boolean {
        val normalized = normalizeForSuffixMatch(path)
        return OTEL_ALLOWED_SUFFIXES.any { suffix -> normalized.endsWith(suffix, ignoreCase = true) }
    }

    private fun normalizeForSuffixMatch(path: String): String {
        val slashes = path.replace('\\', '/')
        return if (slashes.startsWith('/')) slashes else "/$slashes"
    }
}
