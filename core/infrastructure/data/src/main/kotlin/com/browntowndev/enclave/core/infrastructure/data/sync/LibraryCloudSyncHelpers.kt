package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import android.net.Uri
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException

internal fun decryptLibraryItem(
    healer: SensitivePersistenceSelfHealer,
    item: LibraryItemEntity,
): LibraryItemEntity = SensitiveEntityFieldEncryptors.decrypt(item, healer, null)

internal fun encryptLibraryItemUrl(
    healer: SensitivePersistenceSelfHealer,
    id: String,
    field: String,
    value: String,
): String? =
    LibraryLegacyAadRegistry.encryptField(
        healer = healer,
        binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, field, id),
        value = value,
    )

internal fun parseLibrarySourceKind(
    raw: String,
    itemId: String,
): LibrarySourceKind =
    LibrarySourceKind.entries.firstOrNull { it.name == raw }
        ?: throw IllegalArgumentException("Unknown library source_kind '$raw' for item=$itemId")

internal suspend fun localLibraryFileExists(
    context: Context,
    uri: String?,
): Boolean {
    if (uri.isNullOrBlank()) return false
    return withContext(Dispatchers.IO) {
        if (uri.startsWith("content://")) {
            try {
                context.contentResolver.openInputStream(Uri.parse(uri))?.use { true } ?: false
            } catch (_: FileNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        } else {
            val path = uri.removePrefix("file://")
            path.isNotBlank() && !path.startsWith("http") && File(path).exists()
        }
    }
}
