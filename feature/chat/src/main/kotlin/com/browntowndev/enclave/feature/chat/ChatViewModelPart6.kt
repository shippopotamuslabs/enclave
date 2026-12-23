package com.browntowndev.enclave.feature.chat

/**
 * CAC chooser events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.onCacRemoteSessionClick() = cacSessionCoordinator.openChooser(vmScope)

fun ChatViewModel.onCacChooserEnvironmentSelected(environment: String) = cacSessionCoordinator.onEnvironmentSelected(environment)

fun ChatViewModel.onCacChooserSearchQueryChange(query: String) = cacSessionCoordinator.onChooserSearchQueryChange(query)

fun ChatViewModel.onCacFromGitHubClick() = cacSessionCoordinator.onFromGitHubClicked()

fun ChatViewModel.onCacRepoPickerBack() = cacSessionCoordinator.onRepoPickerBack()

fun ChatViewModel.onCacRepoPickerContinueClick() = cacSessionCoordinator.onRepoPickerContinue(vmScope)

fun ChatViewModel.onCacChooserRepositorySelected(repository: String) = cacSessionCoordinator.onRepositorySelected(repository)

fun ChatViewModel.onCacChooserRepoRetry() = cacSessionCoordinator.onRepoRetry(vmScope)

fun ChatViewModel.onCacChooserDismiss() = cacSessionCoordinator.dismissChooser()
