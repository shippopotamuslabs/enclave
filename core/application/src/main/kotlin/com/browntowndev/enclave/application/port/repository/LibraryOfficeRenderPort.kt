package com.browntowndev.enclave.application.port.repository

/** Outcome of converting an Office document package into static, script-free HTML (ENC-1486). */
sealed interface OfficeDocumentRenderResult {
    /** Conversion succeeded; [html] is a self-contained script-free document. */
    data class Rendered(
        val html: String,
    ) : OfficeDocumentRenderResult

    /** Legacy binary OLE2 Office file (`.doc`, `.xls`, `.ppt`) without OOXML structure. */
    data object UnsupportedLegacyFormat : OfficeDocumentRenderResult

    /** Encrypted OLE2 Office package carrying an `EncryptedPackage` stream. */
    data object PasswordProtected : OfficeDocumentRenderResult

    /** Missing required OOXML entries, malformed XML/ZIP, or safety-cap rejection. */
    data object InvalidOrCorrupt : OfficeDocumentRenderResult
}

/**
 * Converts already-resolved decrypted Office document bytes into script-free HTML
 * for the fullscreen document viewer (ENC-1486).
 */
interface LibraryOfficeRenderPort {
    suspend fun renderToHtml(
        bytes: ByteArray,
        mimeType: String,
    ): OfficeDocumentRenderResult
}
