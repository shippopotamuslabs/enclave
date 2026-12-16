package com.browntowndev.enclave.domain.model.error

class EmbeddingModelNotReadyException(
    message: String,
) : IllegalStateException(message)
