package com.browntowndev.enclave.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.nio.file.Files
import java.nio.file.Path
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.io.path.readText

/**
 * ENC-356: Android 12+ device-to-device transfer stays enabled when `allowBackup` is false
 * unless `android:dataExtractionRules` excludes every backup domain.
 */
class DataExtractionRulesTest {
    @Test
    fun manifestWiresDataExtractionRulesAndKeepsCloudBackupDisabled() {
        val manifest = projectRoot().resolve("app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
    }

    @Test
    fun extractionRulesExcludeEveryDomainFromCloudBackupAndDeviceTransfer() {
        val rules = projectRoot().resolve("app/src/main/res/xml/data_extraction_rules.xml")
        assertTrue(Files.isRegularFile(rules))
        val factory =
            DocumentBuilderFactory.newInstance().apply {
                setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                isExpandEntityReferences = false
            }
        val document = factory.newDocumentBuilder().parse(rules.toFile())
        for (section in listOf("cloud-backup", "device-transfer")) {
            val sections = document.getElementsByTagName(section)
            assertEquals(1, sections.length, section)
            val excludes = (sections.item(0) as Element).getElementsByTagName("exclude")
            val excludedDomains =
                (0 until excludes.length)
                    .map { index -> (excludes.item(index) as Element).getAttribute("domain") }
                    .toSet()
            assertEquals(EVERY_BACKUP_DOMAIN, excludedDomains, section)
        }
    }

    private fun projectRoot(): Path {
        var current = Path.of(System.getProperty("user.dir"))
        while (current.parent != null && !Files.exists(current.resolve("settings.gradle.kts"))) {
            current = current.parent
        }
        return current
    }

    private companion object {
        val EVERY_BACKUP_DOMAIN =
            setOf(
                "root",
                "file",
                "database",
                "sharedpref",
                "external",
                "device_root",
                "device_file",
                "device_database",
                "device_sharedpref",
            )
    }
}
