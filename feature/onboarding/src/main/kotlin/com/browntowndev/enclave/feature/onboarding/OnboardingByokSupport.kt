package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus

internal fun ApiConnectionTestStatus.resetIfSucceeded(): ApiConnectionTestStatus =
    if (this == ApiConnectionTestStatus.SUCCESS) ApiConnectionTestStatus.IDLE else this
