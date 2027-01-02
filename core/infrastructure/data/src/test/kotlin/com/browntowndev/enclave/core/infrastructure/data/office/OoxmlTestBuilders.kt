package com.browntowndev.enclave.core.infrastructure.data.office

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Shared helper for constructing valid in-memory OOXML ZIP packages in unit tests. */
internal fun buildTestZip(entries: Map<String, ByteArray>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        entries.forEach { (name, data) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

internal fun textEntries(vararg pairs: Pair<String, String>): Map<String, ByteArray> =
    pairs.associate { (path, content) -> path to content.toByteArray(Charsets.UTF_8) }

internal val SAMPLE_PNG_BYTES: ByteArray =
    byteArrayOf(
        0x89.toByte(),
        0x50,
        0x4E,
        0x47,
        0x0D,
        0x0A,
        0x1A,
        0x0A,
    )
