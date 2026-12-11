package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

fun interface UtilityModelAssets {
    fun readText(path: String): String
}

class AndroidUtilityModelAssets
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : UtilityModelAssets {
        override fun readText(path: String): String =
            context.assets
                .open(path)
                .bufferedReader()
                .use { reader -> reader.readText() }
    }
