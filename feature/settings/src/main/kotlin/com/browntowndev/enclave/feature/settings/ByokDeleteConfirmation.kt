package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.inference.ApiProvider

private fun confirmByokDelete(
    target: ByokDeleteTarget,
    hideSheet: () -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit,
) {
    when (target) {
        is ByokDeleteTarget.Asset ->
            confirmAssetDelete(target, hideSheet, onDeleteApiModelAsset, onDeleteVaultCredential)
        is ByokDeleteTarget.Config -> onDeleteApiModelConfig(target.id, hideSheet)
    }
}

private fun confirmAssetDelete(
    target: ByokDeleteTarget.Asset,
    hideSheet: () -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit,
) {
    if (target.vaultCredentialId != null) {
        onDeleteVaultCredential(
            VaultDeleteRequest(
                credentialsId = ApiCredentialsId(target.id),
                vaultCredentialId = target.vaultCredentialId,
                provider = target.provider,
            ),
            hideSheet,
        )
    } else {
        onDeleteApiModelAsset(target.id, hideSheet)
    }
}

@Composable
internal fun ByokDeleteConfirmationDialog(byokDeleteConfirmationDialogArgs: ByokDeleteConfirmationDialogArgs) {
    DeleteConfirmationDialog(
        title = byokDeleteTitle(byokDeleteConfirmationDialogArgs.target),
        message = byokDeleteMessage(byokDeleteConfirmationDialogArgs.target),
        confirmLabel = "Delete",
        onConfirm = {
            byokDeleteConfirmationDialogArgs.onDismiss()
            confirmByokDelete(
                target = byokDeleteConfirmationDialogArgs.target,
                hideSheet = byokDeleteConfirmationDialogArgs.hideSheet,
                onDeleteApiModelAsset = byokDeleteConfirmationDialogArgs.onDeleteApiModelAsset,
                onDeleteApiModelConfig = byokDeleteConfirmationDialogArgs.onDeleteApiModelConfig,
                onDeleteVaultCredential = byokDeleteConfirmationDialogArgs.onDeleteVaultCredential,
            )
        },
        onDismiss = byokDeleteConfirmationDialogArgs.onDismiss,
    )
}

internal fun byokDeleteTitle(target: ByokDeleteTarget): String =
    if (target is ByokDeleteTarget.Asset) "Delete Provider?" else "Delete Preset?"

internal fun byokDeleteMessage(target: ByokDeleteTarget): String =
    when (target) {
        is ByokDeleteTarget.Asset -> assetDeleteMessage(target)
        is ByokDeleteTarget.Config -> "Delete ${target.displayName}? This preset will be removed."
    }

private fun assetDeleteMessage(target: ByokDeleteTarget.Asset): String =
    "Delete ${target.displayName}? This removes the provider and all of its presets." +
        if (target.vaultCredentialId != null) {
            " The key in your vault will also be deleted."
        } else {
            ""
        }

internal data class ByokDeleteConfirmationDialogArgs(
    val target: ByokDeleteTarget,
    val onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    val onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    val onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit,
    val hideSheet: () -> Unit,
    val onDismiss: () -> Unit,
)

internal sealed interface ByokDeleteTarget {
    val displayName: String

    data class Asset(
        val id: String,
        override val displayName: String,
        val vaultCredentialId: String? = null,
        val provider: ApiProvider,
    ) : ByokDeleteTarget {
        companion object {
            internal fun fromUiAsset(asset: ApiModelAssetUi): Asset =
                Asset(
                    asset.credentialsId,
                    asset.displayName,
                    asset.draftVaultValues().existingVaultCredentialId,
                    asset.provider.toDomain(),
                )
        }
    }

    data class Config(
        val id: String,
        override val displayName: String,
    ) : ByokDeleteTarget
}
