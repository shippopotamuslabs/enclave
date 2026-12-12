package com.browntowndev.enclave.domain.model.inference

/**
 * Enum representing the file format of the model.
 */
enum class ModelFileFormat(
    val extension: String,
) {
    LITERTLM(".litertlm"),

    LITERT_ALIAS(".litertlm"),

    GGUF(".gguf"),

    BIN(".bin"),

    ONNX(".onnx"),

    SAFETENSORS(".safetensors"),

    TXT(".txt"),

    ;

    companion object {
        /** Resolves the format from a file name's extension, or null if no format matches. */
        fun fromFileName(fileName: String): ModelFileFormat? =
            entries.firstOrNull { fileName.endsWith(it.extension, ignoreCase = true) }
    }
}
