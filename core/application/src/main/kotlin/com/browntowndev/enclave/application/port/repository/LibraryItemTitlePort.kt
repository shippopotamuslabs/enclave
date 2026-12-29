package com.browntowndev.enclave.application.port.repository

/**
 * File-content title extraction (ENC-1091): HTML `<title>` for pages,
 * `/Title` for PDFs, `dc:title` core properties for Office packages.
 * Returns null when the file carries no usable title; the caller falls
 * back to the filename.
 */
interface LibraryItemTitlePort {
    fun titleFor(
        bytes: ByteArray,
        mimeType: String,
        fileName: String,
    ): String?
}
