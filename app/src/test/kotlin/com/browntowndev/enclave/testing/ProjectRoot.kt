package com.browntowndev.enclave.testing

import java.nio.file.Files
import java.nio.file.Path

internal fun projectRoot(): Path {
    var current = Path.of(System.getProperty("user.dir"))
    while (current.parent != null && !Files.exists(current.resolve("settings.gradle.kts"))) {
        current = current.parent
    }
    return current
}
