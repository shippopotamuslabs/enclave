package com.browntowndev.enclave.domain.model.inference

/**
 * Enum representing the file format of the model.
 */
enum class ModelFileFormat(
    val extension: String,
    val apiValue: String,
) {
    LITERTLM(".litertlm", "LITERTLM"),

    LITERT_ALIAS(".litertlm", "LITERT"),

    GGUF(".gguf", "GGUF"),

    BIN(".bin", "BIN"),

    ONNX(".onnx", "ONNX"),

    SAFETENSORS(".safetensors", "SAFETENSORS"),

    TXT(".txt", "TXT"),

    ;

    companion object {
        /** Resolves the format from a file name's extension, or null if no format matches. */
        fun fromFileName(fileName: String): ModelFileFormat? =
            entries.firstOrNull { fileName.endsWith(it.extension, ignoreCase = true) }

        /** Resolves the format from its wire value ([apiValue]), or null if no format matches. */
        fun fromApiValue(value: String): ModelFileFormat? = entries.firstOrNull { it.apiValue == value }
    }
}
