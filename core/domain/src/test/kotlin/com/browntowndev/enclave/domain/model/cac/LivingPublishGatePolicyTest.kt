package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.MessageDigest

class LivingPublishGatePolicyTest {
    @Test
    fun check_staticDocWithoutStatePassesWithoutSchema() {
        val precheck = check(html = "<html><body>static</body></html>")
        assertTrue(precheck is LivingPublishPrecheck.Passed)
        assertEquals(null, (precheck as LivingPublishPrecheck.Passed).plan.schemaJson)
    }

    @Test
    fun check_forbiddenStorageApiFails() {
        val html = livingHtml(extraBody = "<script>localStorage.setItem('a','b')</script>")
        val failures = failuresOf(check(html = html))
        assertTrue(failures.any { it.reason == PublishGateFailureReason.FORBIDDEN_STORAGE_API }, failures.toString())
    }

    @Test
    fun check_externalReferenceFailsButDataUriPasses() {
        val external = failuresOf(check(html = livingHtml(extraBody = "<img src=\"https://example.com/x.png\">")))
        assertTrue(external.any { it.reason == PublishGateFailureReason.EXTERNAL_REFERENCE }, external.toString())

        val dataUri = check(html = livingHtml(extraBody = "<img src=\"data:image/png;base64,AAAA\">"))
        assertTrue(dataUri is LivingPublishPrecheck.Passed)
    }

    @Test
    fun check_bridgeMissingWithSchemaFails() {
        val html = schemaHtml(body = "<p>no bridge here</p>")
        val failures = failuresOf(check(html = html))
        assertTrue(failures.any { it.reason == PublishGateFailureReason.BRIDGE_NOT_REFERENCED }, failures.toString())
    }

    @Test
    fun check_missingSchemaWhenItemCarriesStateFails() {
        val precheck =
            check(
                html = "<html><body><script>window.CACBridge.getState()</script></body></html>",
                existingCarries = true,
                savedState = """{"met":true}""",
            )
        val failures = failuresOf(precheck)
        assertTrue(failures.any { it.reason == PublishGateFailureReason.SCHEMA_MISSING }, failures.toString())
    }

    @Test
    fun check_unmigratedSavedKeyFails() {
        val precheck =
            check(
                html = livingHtml(),
                savedState = """{"discovered":true,"name":"Ciri"}""",
                migrations = null,
            )
        val failures = failuresOf(precheck)
        assertTrue(
            failures.any { it.reason == PublishGateFailureReason.UNMIGRATED_STATE_KEY && it.key == "discovered" },
            failures.toString(),
        )
    }

    @Test
    fun check_renamedKeyPublishesWithSchemaDefaultsFilled() {
        val precheck =
            check(
                html = livingHtml(),
                savedState = """{"discovered":true,"name":"Ciri"}""",
                migrations = CacStateMigrations(renames = mapOf("discovered" to "met")),
            )

        val plan = (precheck as LivingPublishPrecheck.Passed).plan
        assertEquals("""{"level":1,"met":true,"name":"Ciri"}""", canonical(plan.migratedStateJson))
        assertEquals(2, plan.schemaVersion)
        assertTrue(plan.schemaHash?.matches(Regex("[0-9a-f]{64}")) == true)
        assertTrue(plan.loadTestRequired)
    }

    @Test
    fun check_typeMismatchFails() {
        val precheck =
            check(
                html = livingHtml(),
                savedState = """{"met":true,"name":"Ciri","level":"high"}""",
            )
        val failures = failuresOf(precheck)
        assertTrue(
            failures.any { it.reason == PublishGateFailureReason.STATE_TYPE_MISMATCH && it.key == "level" },
            failures.toString(),
        )
    }

    @Test
    fun check_manifestMismatchFailsSchemaInvalid() {
        val found = CacStateSchemaExtractor.extract(livingHtml())
        val precheck =
            LivingPublishGatePolicy.check(
                LivingPublishGateInput(
                    htmlText = livingHtml(),
                    extraction = found,
                    manifestSchemaVersion = 9,
                    manifestSchemaHash = "publisher-digest",
                ),
            )

        val failures = failuresOf(precheck)
        assertTrue(failures.any { it.reason == PublishGateFailureReason.SCHEMA_INVALID }, failures.toString())
    }

    @Test
    fun check_manifestValuesMatchingBlockPass() {
        val found = CacStateSchemaExtractor.extract(livingHtml()) as CacStateSchemaExtraction.Found
        val digest =
            MessageDigest.getInstance("SHA-256").digest(found.blockJson.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        val precheck =
            LivingPublishGatePolicy.check(
                LivingPublishGateInput(
                    htmlText = livingHtml(),
                    extraction = found,
                    manifestSchemaVersion = found.schema.version,
                    manifestSchemaHash = digest,
                ),
            )

        assertTrue(precheck is LivingPublishPrecheck.Passed)
    }

    @Test
    fun check_bridgeWithoutSchemaIsLivingAndRefused() {
        val html = "<html><body><script>window.CACBridge.getState();</script></body></html>"
        val failures = failuresOf(check(html = html))
        assertTrue(failures.any { it.reason == PublishGateFailureReason.SCHEMA_MISSING }, failures.toString())
    }

    @Test
    fun check_invalidSchemaBlockAloneIsLivingAndRefused() {
        val html =
            "<script type=\"application/json\" data-cac-state-schema>{\"version\":1," +
                "\"keys\":{\"when\":{\"type\":\"date\"}}}</script>" +
                "<script>window.CACBridge.getState();</script>"
        val failures = failuresOf(check(html = html))
        assertTrue(
            failures.any { it.reason == PublishGateFailureReason.SCHEMA_INVALID && it.key == "when" },
            failures.toString(),
        )
    }

    @Test
    fun check_emptyMigrationsDoNotMakeStaticDocLiving() {
        val precheck = check(html = "<html><body>static</body></html>", migrations = CacStateMigrations())
        assertTrue(precheck is LivingPublishPrecheck.Passed)
    }

    @Test
    fun check_forbiddenApiInProsePassesButInScriptFails() {
        val prose = check(html = livingHtml(extraBody = "<p>Never store keys in localStorage.</p>"))
        assertTrue(prose is LivingPublishPrecheck.Passed)

        val scripted = failuresOf(check(html = livingHtml(extraBody = "<script>window.localStorage</script>")))
        assertTrue(
            scripted.any { it.reason == PublishGateFailureReason.FORBIDDEN_STORAGE_API },
            scripted.toString(),
        )
    }

    @Test
    fun check_unquotedSrcsetAndCssUrlExternalRefsFail() {
        val unquoted = failuresOf(check(html = livingHtml(extraBody = "<img src=https://example.com/x.png>")))
        assertTrue(unquoted.any { it.reason == PublishGateFailureReason.EXTERNAL_REFERENCE }, unquoted.toString())

        val srcset = failuresOf(check(html = livingHtml(extraBody = "<img srcset=\"https://example.com/a.png 1x\">")))
        assertTrue(srcset.any { it.reason == PublishGateFailureReason.EXTERNAL_REFERENCE }, srcset.toString())

        val css =
            failuresOf(
                check(html = livingHtml(extraBody = "<style>body{background:url(https://example.com/b.png)}</style>")),
            )
        assertTrue(css.any { it.reason == PublishGateFailureReason.EXTERNAL_REFERENCE }, css.toString())
    }

    @Test
    fun check_uppercaseDataSchemePasses() {
        val precheck = check(html = livingHtml(extraBody = "<img src=\"DATA:image/png;base64,AAAA\">"))
        assertTrue(precheck is LivingPublishPrecheck.Passed)
    }

    @Test
    fun check_computedHashIsSha256OfBlockJson() {
        val found = CacStateSchemaExtractor.extract(livingHtml()) as CacStateSchemaExtraction.Found
        val plan = (check(html = livingHtml()) as LivingPublishPrecheck.Passed).plan
        val expected =
            MessageDigest.getInstance("SHA-256").digest(found.blockJson.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        assertEquals(expected, plan.schemaHash)
    }

    @Test
    fun check_droppedKeyDoesNotFailAndUnknownDefaultKeyFails() {
        val dropped =
            check(
                html = livingHtml(),
                savedState = """{"met":true,"name":"Ciri","legacy":"x"}""",
                migrations = CacStateMigrations(drops = listOf("legacy")),
            )
        assertTrue(dropped is LivingPublishPrecheck.Passed)

        val ghostDefault =
            check(
                html = livingHtml(),
                savedState = """{"met":true}""",
                migrations = CacStateMigrations(defaults = mapOf("ghost" to "1")),
            )
        val failures = failuresOf(ghostDefault)
        assertTrue(
            failures.any { it.reason == PublishGateFailureReason.UNKNOWN_STATE_KEY && it.key == "ghost" },
            failures.toString(),
        )
    }

    private fun check(
        html: String,
        savedState: String? = null,
        migrations: CacStateMigrations? = null,
        existingCarries: Boolean = false,
    ): LivingPublishPrecheck =
        LivingPublishGatePolicy.check(
            LivingPublishGateInput(
                htmlText = html,
                extraction = CacStateSchemaExtractor.extract(html),
                savedStateJson = savedState,
                migrations = migrations,
                existingCarriesStateOrSchema = existingCarries,
            ),
        )

    private fun failuresOf(precheck: LivingPublishPrecheck): List<PublishGateFailure> =
        (precheck as LivingPublishPrecheck.Failed).reasons

    private fun canonical(stateJson: String?): String {
        val element = kotlinx.serialization.json.Json.parseToJsonElement(stateJson.orEmpty())
        val obj = element as kotlinx.serialization.json.JsonObject
        return obj.entries.sortedBy { it.key }.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
    }

    private fun livingHtml(extraBody: String = ""): String = schemaHtml(body = bridgeScript() + extraBody)

    private fun schemaHtml(body: String): String =
        "<!DOCTYPE html><html><head>" +
            "<script type=\"application/json\" data-cac-state-schema>" +
            "{\"version\":2,\"keys\":{\"met\":{\"type\":\"boolean\",\"default\":false}," +
            "\"name\":{\"type\":\"string\",\"default\":\"\"},\"level\":{\"type\":\"number\",\"default\":1}}}" +
            "</script></head><body>$body</body></html>"

    private fun bridgeScript(): String = "<script>const s = window.CACBridge.getState();</script>"
}
