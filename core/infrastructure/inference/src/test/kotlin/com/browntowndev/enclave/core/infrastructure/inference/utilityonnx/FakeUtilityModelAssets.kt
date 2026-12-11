package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import java.io.FileNotFoundException

internal class FakeUtilityModelAssets(
    vararg assets: Pair<String, String>,
) : UtilityModelAssets {
    private val contents = assets.toMap()

    override fun readText(path: String): String = contents[path] ?: throw FileNotFoundException(path)
}
