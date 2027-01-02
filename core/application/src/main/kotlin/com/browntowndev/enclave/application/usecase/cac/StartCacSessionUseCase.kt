package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.decisionTrace
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts a CAC session for a chat and binds it (ENC-384): delegates to the
 * lifecycle port, which owns daemon create plus the provisioning poll and
 * persists the binding before returning. Throws CacRemoteException
 * subtypes from the port for transport/configuration failures.
 */
@Singleton
class StartCacSessionUseCase
    @Inject
    constructor(
        private val lifecyclePort: CacSessionLifecyclePort,
        private val entitlementPort: EntitlementPort,
        private val clock: Clock = SystemClock(),
        private val telemetry: Telemetry = NoopTelemetry,
    ) {
        // ENC-1493: mirrors session.create optional branch/checkpoint_id wire parameters alongside livingDocumentContext.
        @Suppress("LongParameterList")
        suspend operator fun invoke(
            chatId: String,
            environment: String?,
            project: String?,
            livingDocumentContext: LivingDocumentEditContext? = null,
            branch: String? = null,
            checkpointId: String? = null,
        ): CacChatBinding {
            val entitlementState = entitlementPort.entitlementState.value
            val cacAccess = entitlementState.toCacAccess()
            telemetry.emitDecisionTraceSafely(
                decisionTrace(
                    clock = clock,
                    point = DecisionTracePoint.SURFACE_OBSERVED,
                    surface = DecisionSurface.SESSION_GATE,
                    entitlementStateKind = entitlementState.toTraceKind(),
                    cacAccess = cacAccess,
                ),
            )
            if (cacAccess != CacAccess.Live) {
                throw CacRemoteException.NotConfigured
            }
            return lifecyclePort.createAndBind(
                chatId = chatId,
                environment = environment,
                project = project,
                livingDocumentContext = livingDocumentContext,
                branch = branch,
                checkpointId = checkpointId,
            )
        }
    }
