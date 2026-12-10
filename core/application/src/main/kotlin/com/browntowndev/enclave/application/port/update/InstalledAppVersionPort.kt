package com.browntowndev.enclave.application.port.update

/**
 * Exposes the installed app version code to the domain layer.
 *
 * Implemented in `:app` by reading the package info (domain code cannot touch
 * `PackageManager` directly).
 */
interface InstalledAppVersionPort {
    val installedVersionCode: Int
}
