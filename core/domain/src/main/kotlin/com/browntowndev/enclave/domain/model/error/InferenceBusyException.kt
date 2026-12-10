package com.browntowndev.enclave.domain.model.error

class InferenceBusyException(
    message: String = "Another message is in progress. Please wait until it completes.",
) : IllegalStateException(message)
