package com.browntowndev.enclave.core.infrastructure.data.download

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores and verifies per-file SHA-256 manifests for multi-file QNN/MNN model packs inside
 * app-internal storage ([Context.getFilesDir]), preventing unverified execution of external-storage
 * pack files that were modified, removed, or injected after installation.
 */
@Singleton
class QnnPackManifestStore internal constructor(
    private val filesDir: File,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(context.filesDir)

    fun writeManifest(
            packSubdir: String,
            expectedPackSha256: String,
            packDir: File,
        ) {
            val expectedHash = expectedPackSha256.trim().lowercase()
            require(expectedHash.isNotEmpty()) { "Pack SHA-256 must not be blank." }
            val canonicalPackDir = packDir.canonicalFile
            require(canonicalPackDir.isDirectory) { "Pack directory does not exist: ${packDir.path}" }

            val entries = collectPackFiles(canonicalPackDir)
            require(entries.isNotEmpty()) { "Pack directory contains no regular files: ${packDir.path}" }

            val manifestFile = manifestFileFor(packSubdir)
            manifestFile.parentFile?.mkdirs()
            val tempFile = File(manifestFile.parentFile, "${manifestFile.name}.tmp")
            val content =
                buildString {
                    append(PACK_HASH_PREFIX).append(expectedHash).append('\n')
                    entries.forEach { (relPath, file) ->
                        append(relPath)
                            .append('\t')
                            .append(file.length())
                            .append('\t')
                            .append(sha256Hex(file))
                            .append('\n')
                    }
                }
            tempFile.writeText(content)
            if (manifestFile.exists()) {
                manifestFile.delete()
            }
            if (!tempFile.renameTo(manifestFile)) {
                tempFile.copyTo(manifestFile, overwrite = true)
                tempFile.delete()
            }
        }

        fun verifyPack(
            packSubdir: String,
            expectedPackSha256: String,
            packDir: File,
        ): Boolean {
            val expectedHash = expectedPackSha256.trim().lowercase()
            val canonicalPackDir = packDir.canonicalFile
            val manifestFile = manifestFileFor(packSubdir)
            val parsed =
                if (expectedHash.isNotEmpty() && canonicalPackDir.isDirectory && manifestFile.isFile) {
                    parseManifest(manifestFile)
                } else {
                    null
                }
            if (parsed == null || !parsed.packSha256.equals(expectedHash, ignoreCase = true)) {
                return false
            }

            val actualFiles = collectPackFiles(canonicalPackDir)
            return actualFiles.keys == parsed.entries.keys &&
                parsed.entries.all { (relPath, entry) ->
                    val file = actualFiles[relPath]
                    file != null &&
                        file.isFile &&
                        file.length() == entry.sizeBytes &&
                        sha256Hex(file).equals(entry.sha256, ignoreCase = true)
                }
        }

        private fun collectPackFiles(canonicalPackDir: File): Map<String, File> {
            val parentPrefix = canonicalPackDir.path + File.separator
            return canonicalPackDir
                .walkTopDown()
                .filter { it.isFile }
                .mapNotNull { file ->
                    val canonical = file.canonicalFile
                    if (!canonical.path.startsWith(parentPrefix)) return@mapNotNull null
                    val relPath = canonical.path.removePrefix(parentPrefix).replace(File.separatorChar, '/')
                    relPath to canonical
                }.sortedBy { it.first }
                .toMap()
        }

        private fun parseManifest(manifestFile: File): ParsedManifest? =
            runCatching {
                val lines = manifestFile.readLines().filter { it.isNotBlank() }
                if (lines.size < 2 || !lines.first().startsWith(PACK_HASH_PREFIX)) return@runCatching null
                val packHash = lines.first().removePrefix(PACK_HASH_PREFIX).trim()
                if (packHash.isEmpty()) return@runCatching null
                val entries = LinkedHashMap<String, ManifestEntry>(lines.size - 1)
                for (line in lines.drop(1)) {
                    val parts = line.split('\t')
                    if (parts.size != 3) return@runCatching null
                    val size = parts[1].toLongOrNull() ?: return@runCatching null
                    val sha = parts[2].trim()
                    if (parts[0].isBlank() || sha.isEmpty()) return@runCatching null
                    entries[parts[0]] = ManifestEntry(sizeBytes = size, sha256 = sha)
                }
                ParsedManifest(packSha256 = packHash, entries = entries)
            }.getOrNull()

        private fun manifestFileFor(packSubdir: String): File {
            val safeName = packSubdir.replace(Regex("[^A-Za-z0-9_-]"), "_")
            require(safeName.isNotBlank()) { "Invalid QNN pack subdir: $packSubdir" }
            val dir = File(filesDir, MANIFEST_DIR_NAME)
            return File(dir, "$safeName.sha256")
        }

        private fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered(HASH_BUFFER_BYTES).use { input ->
                val buffer = ByteArray(HASH_BUFFER_BYTES)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
        }

        private data class ManifestEntry(
            val sizeBytes: Long,
            val sha256: String,
        )

        private data class ParsedManifest(
            val packSha256: String,
            val entries: Map<String, ManifestEntry>,
        )

        private companion object {
            private const val MANIFEST_DIR_NAME = "model_manifests"
            private const val PACK_HASH_PREFIX = "pack_sha256="
            private const val HASH_BUFFER_BYTES = 64 * 1024
        }
    }
