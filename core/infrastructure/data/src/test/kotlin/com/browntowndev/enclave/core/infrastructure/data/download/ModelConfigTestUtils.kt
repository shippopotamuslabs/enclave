package com.browntowndev.enclave.core.infrastructure.data.download

import java.io.File

internal fun resolveRepoRootModelConfig(): File {
    val moduleDir = File(System.getProperty("user.dir") ?: ".")
    val candidates =
        listOf(
            File(moduleDir, "model_config.json"),
            File(moduleDir.parentFile?.parentFile?.parentFile, "model_config.json"),
            File(moduleDir.parentFile?.parentFile, "model_config.json"),
            File(moduleDir.parentFile, "model_config.json"),
        )
    return candidates.first { it.exists() }
}
