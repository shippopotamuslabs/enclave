package com.browntowndev.enclave.feature.chat.workbench

import com.browntowndev.enclave.application.usecase.cac.ApproveCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentSummariesUseCase
import com.browntowndev.enclave.application.usecase.cac.PublishCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.cac.SaveCacEnvironmentDraftUseCase
import javax.inject.Inject

/**
 * GitHub-connection dependencies for [WorkbenchViewModel]. Grouped so the
 * ViewModel stays under the constructor-parameter threshold (ENC-943).
 */
class WorkbenchConnectionDeps
    @Inject
    constructor(
        val getGitHubConnection: GetGitHubConnectionUseCase,
        val getGitHubConnectUrl: GetGitHubConnectUrlUseCase,
        val saveEnvironmentDraft: SaveCacEnvironmentDraftUseCase,
    )

/** Environment lifecycle dependencies for [WorkbenchViewModel] (ENC-943 grouping). */
class WorkbenchEnvironmentDeps
    @Inject
    constructor(
        val getEnvironmentForApproval: GetCacEnvironmentForApprovalUseCase,
        val approveEnvironment: ApproveCacEnvironmentUseCase,
        val publishEnvironment: PublishCacEnvironmentUseCase,
        val listEnvironments: ListCacEnvironmentSummariesUseCase,
    )
