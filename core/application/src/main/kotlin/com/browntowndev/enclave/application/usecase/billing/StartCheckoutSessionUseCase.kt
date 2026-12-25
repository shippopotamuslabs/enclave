package com.browntowndev.enclave.application.usecase.billing

import com.browntowndev.enclave.application.port.billing.CheckoutSessionPort
import javax.inject.Inject

open class StartCheckoutSessionUseCase
    @Inject
    constructor(
        private val checkoutSessionPort: CheckoutSessionPort,
    ) {
        open suspend operator fun invoke(): Result<String> = checkoutSessionPort.createCheckoutUrl()
    }
