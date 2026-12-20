package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.ModelConfigProviderPort

/** Configurable [ModelConfigProviderPort] fake (ENC-266). */
class FakeModelConfigProvider(
    var path: String = "/fake/models",
) : ModelConfigProviderPort {
    override val modelsDirectoryPath: String
        get() = path
}
