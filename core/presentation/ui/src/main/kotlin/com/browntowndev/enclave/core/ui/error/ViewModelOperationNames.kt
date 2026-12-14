package com.browntowndev.enclave.core.ui.error

/**
 * Operation names shared across modules (ENC-841). Values are telemetry
 * contract keys: bounded dot-separated names, never ids or user input.
 * Single-module operations keep their literals at the call site; only
 * names spelled independently in more than one module live here so a
 * rename cannot silently split one operation's telemetry series.
 */
object ViewModelOperationNames {
    const val AUTH_GOOGLE_SIGNIN = "auth.google.signin"
    const val VAULT_CLOUD_ADOPT = "vault.cloud.adopt"
}
