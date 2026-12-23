package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.artifact.ArtifactExportDestination
import com.browntowndev.enclave.domain.model.artifact.ArtifactExportFormat
import com.browntowndev.enclave.feature.chat.WizardExportDestination
import com.browntowndev.enclave.feature.chat.WizardExportFormat

internal fun exportFormatFor(format: WizardExportFormat?): ArtifactExportFormat =
    when (format) {
        WizardExportFormat.PDF -> ArtifactExportFormat.PDF
        WizardExportFormat.WORD -> ArtifactExportFormat.WORD
        WizardExportFormat.BOTH -> ArtifactExportFormat.BOTH
        null -> ArtifactExportFormat.PDF
    }

internal fun exportDestinationFor(destination: WizardExportDestination?): ArtifactExportDestination =
    when (destination) {
        WizardExportDestination.SHARE -> ArtifactExportDestination.SHARE
        WizardExportDestination.DOWNLOAD -> ArtifactExportDestination.DOWNLOAD
        null -> ArtifactExportDestination.SHARE
    }
