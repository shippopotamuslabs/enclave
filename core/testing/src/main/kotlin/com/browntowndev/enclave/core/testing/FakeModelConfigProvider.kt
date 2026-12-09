package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.ModelConfigProvider

/** Configurable [ModelConfigProvider] fake (ENC-266). */
class FakeModelConfigProvider(
    var path: String = "/fake/models",
) : ModelConfigProvider {
    override val modelsDirectoryPath: String
        get() = path
}
