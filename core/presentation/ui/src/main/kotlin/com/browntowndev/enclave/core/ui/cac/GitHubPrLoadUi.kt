package com.browntowndev.enclave.core.ui.cac

import androidx.compose.runtime.Immutable

/** Load wrapper shared by the PR viewer surfaces (ENC-1068). */
@Immutable
sealed interface GitHubPrLoadUi<out T> {
    data object Loading : GitHubPrLoadUi<Nothing>

    data object Empty : GitHubPrLoadUi<Nothing>

    data class Failed(
        val message: String,
    ) : GitHubPrLoadUi<Nothing>

    data class Ready<T>(
        val value: T,
    ) : GitHubPrLoadUi<T>
}
