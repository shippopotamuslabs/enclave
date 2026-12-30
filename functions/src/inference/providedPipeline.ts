import { logger } from 'firebase-functions';
import { defineSecret } from 'firebase-functions/params';
import { EntitlementDocs } from '../entitlement/assertEntitled';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    runHttpProxyGate,
    sendError,
} from '../security/httpProxyGuard';
import { KmsEnvelopeClient, openByokApiKey } from './byokKms';
import { parseRequestJson } from './byokShared';
import { ByokVaultStore } from './byokVaultStore';
import { isValidCredentialId } from './credentialId';
import { UsageLedgerRepository } from './usageLedger';
import { resolveUsagePeriod, USAGE_HOLD_TTL_MS } from './usageMeter';

/**
 * ENC-1164 (review): the shared Provided-request pipeline behind
 * `providedSearch` (ENC-1156/1162) and `providedMedia` (ENC-1164).
 * Both endpoint families run the identical gate -> branch ->
 * reserve/settle skeleton; only the messages, charge, secret, and
 * upstream execution differ, so those are the config seams here.
 *
 * Pipeline semantics (unchanged from the inlined originals):
 * method (405) -> revocation-checked ID token (401) -> entitlement
 * (403 entitlement_required) -> shared proxy rate-limit bucket (429)
 * -> `credentialId` discrimination (present selects BYOK; an invalid
 * id is 400; absent is Provided) -> branch validation (400) ->
 * [Provided] server-secret presence (503, never charged) ->
 * allowance reserve (500 unresolved/failed, 402 exhausted, always
 * before upstream) -> upstream -> settle fixed charge on success /
 * release with no charge on failure. BYOK loads the caller's
 * vaulted credential for the validated provider id (404 on missing
 * or provider-mismatch, 500 when the vault is unwired or the decrypt
 * fails) and delegates execution + response to the endpoint's BYOK
 * callback; nothing is ever reserved on that branch.
 */
export interface ProvidedPipelineDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: {
        assertAndRecord(uid: string, nowMs: number): Promise<void>;
    };
    repo: Pick<UsageLedgerRepository, 'reserve' | 'settle' | 'release'>;
    getEntitlementDocs: (uid: string) => Promise<EntitlementDocs>;
    nowMs: () => number;
    newReservationId: () => string;
    /**
     * Vault access for the BYOK branch. Optional so Provided-only
     * deployments/tests need no vault wiring; a BYOK-branch request
     * without them is a 500 (server misconfiguration), never a
     * fallthrough to the metered Provided flow.
     */
    byokStore?: ByokVaultStore;
    byokKms?: KmsEnvelopeClient;
}

export type ProvidedUpstreamOutcome =
    | { kind: 'success'; body: unknown }
    | { kind: 'failure'; releaseReason: string };

export interface ProvidedPipelineConfig<D extends ProvidedPipelineDeps, V> {
    /** Log prefix, e.g. `'provided search'` / `'provided media'`. */
    label: string;
    /** Operation id; also the ledger reserve `model` label. */
    operationId: string;
    unauthenticatedMessage: string;
    rateLimitedMessage: string;
    notConfiguredCode: string;
    notConfiguredMessage: string;
    getSecret: (deps: D) => string | undefined;
    // Validators are async (ENC-1101 media pricing resolves
    // against the cached pricing blob); sync validators wrap in
    // async arrows at the config sites.
    validateProvided: (body: Record<string, unknown> | undefined) => Promise<V | undefined>;
    validateByok: (body: Record<string, unknown> | undefined) => Promise<V | undefined>;
    chargeMicroUsd: (validated: V) => number;
    /** Vault provider id the BYOK branch must match for this request. */
    byokProviderIdFor: (validated: V) => string;
    runProvided: (
        deps: D,
        uid: string,
        validated: V,
        secret: string,
    ) => Promise<ProvidedUpstreamOutcome>;
    runByok: (
        deps: D,
        res: HttpProxyResponseLike,
        uid: string,
        validated: V,
        body: Record<string, unknown>,
        apiKey: string,
    ) => Promise<void>;
}

/** Reads a Gen 2 secret value, treating any accessor failure as unset. */
export function secretValue(secret: ReturnType<typeof defineSecret>): string | undefined {
    try {
        const value = secret.value();
        return value === undefined ? undefined : value;
    } catch {
        return undefined;
    }
}

type ProvidedReserveResult =
    | { ok: true; reservationId: string; periodKey: string }
    | { ok: false };

export async function handleProvidedRequest<D extends ProvidedPipelineDeps, V>(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: D,
    config: ProvidedPipelineConfig<D, V>,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    const { label, operationId } = config;

    let uid: string;
    try {
        const gate = await runHttpProxyGate({
            authorization: req.headers.authorization,
            verifyIdToken: deps.verifyIdToken,
            assertEntitled: deps.assertEntitled,
            rateLimiter: deps.rateLimiter,
            nowMs: deps.nowMs,
        });
        if (!gate.ok) {
            // ENC-1327: log the gate's refusal classification, mirroring
            // otelProxy's otel_proxy_gate_rejected fields. Bounded
            // enum/code values only; never token material.
            logger.warn(`${label}: gate rejected`, {
                operation: operationId,
                status: gate.code === 'unauthenticated' ? 401 : gate.code === 'permission-denied' ? 403 : 429,
                gateCode: gate.code,
                reason: gate.code === 'unauthenticated' ? gate.reason : gate.code,
                ...(gate.code === 'unauthenticated' && gate.authErrorCode
                    ? { authErrorCode: gate.authErrorCode }
                    : {}),
            });
            if (gate.code === 'unauthenticated') {
                sendError(res, 401, 'unauthenticated', config.unauthenticatedMessage);
            } else if (gate.code === 'permission-denied') {
                sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
            } else {
                sendError(res, 429, 'rate_limited', config.rateLimitedMessage);
            }
            return;
        }
        uid = gate.uid;
    } catch {
        logger.error(`${label}: gate failed`, { operation: operationId });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }

    const body = parseRequestJson(req);

    // Discrimination, exactly like the chat BYOK proxy: a
    // `credentialId` field in the body selects the vault branch. The
    // shared gate above has already run, so 401/403/429 precede every
    // branch decision. Absent `credentialId` is the Provided flow.
    if (body?.credentialId !== undefined) {
        const credentialId = body.credentialId;
        if (!isValidCredentialId(credentialId)) {
            sendError(res, 400, 'invalid_request', 'Invalid request.');
            return;
        }
        const validated = await config.validateByok(body);
        if (validated === undefined) {
            sendError(res, 400, 'invalid_request', 'Invalid request.');
            return;
        }
        if (!deps.byokStore || !deps.byokKms) {
            logger.error(`${label} BYOK: vault not wired`, { operation: operationId });
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
        let apiKey: string;
        try {
            const record = await deps.byokStore.get(uid, credentialId);
            if (!record || record.provider !== config.byokProviderIdFor(validated)) {
                sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
                return;
            }
            apiKey = await openByokApiKey(deps.byokKms, record);
        } catch {
            logger.error(`${label} BYOK: credential load failed`, {
                uid,
                operation: operationId,
            });
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
        await config.runByok(deps, res, uid, validated, body, apiKey);
        return;
    }

    const validated = await config.validateProvided(body);
    if (validated === undefined) {
        sendError(res, 400, 'invalid_request', 'Invalid request.');
        return;
    }

    let secret: string | undefined;
    try {
        secret = config.getSecret(deps);
    } catch {
        secret = undefined;
    }
    if (secret === undefined || secret.trim().length === 0) {
        // Distinct server-configuration failure: never crash, never
        // charge, and never reach upstream without a provider key.
        logger.error(`${label}: provider secret not configured`, {
            operation: operationId,
        });
        sendError(res, 503, config.notConfiguredCode, config.notConfiguredMessage);
        return;
    }

    const chargeMicroUsd = config.chargeMicroUsd(validated);
    const nowMs = deps.nowMs();
    let reservation: ProvidedReserveResult;
    try {
        const docs = await deps.getEntitlementDocs(uid);
        const period = resolveUsagePeriod(docs, nowMs);
        if (!period) {
            // Entitled but no finite allowance period: fail closed
            // like the proxy meter. Never serve unmetered.
            logger.warn(`${label}: allowance unresolved`, { uid });
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
        const reserveResult = await deps.repo.reserve({
            uid,
            period,
            kind: 'compute',
            model: operationId,
            estimatedMicroUsd: chargeMicroUsd,
            nowMs,
            holdTtlMs: USAGE_HOLD_TTL_MS,
            reservationId: deps.newReservationId(),
        });
        reservation = reserveResult.ok
            ? {
                  ok: true,
                  reservationId: reserveResult.reservationId,
                  periodKey: reserveResult.periodKey,
              }
            : { ok: false };
    } catch {
        logger.error(`${label}: usage reserve failed`, { uid, operation: operationId });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    if (!reservation.ok) {
        sendError(res, 402, 'allowance_exhausted', 'Monthly allowance exhausted.');
        return;
    }
    const reservationId = reservation.reservationId;
    const periodKey = reservation.periodKey;

    const releaseHold = async (reason: string): Promise<void> => {
        try {
            await deps.repo.release({
                uid,
                periodKey,
                reservationId,
                nowMs: deps.nowMs(),
            });
        } catch {
            logger.warn(`${label}: usage release failed`, {
                uid,
                reservationId,
                reason,
            });
        }
    };

    const outcome = await config.runProvided(deps, uid, validated, secret);
    if (outcome.kind === 'failure') {
        await releaseHold(outcome.releaseReason);
        sendError(res, 502, 'upstream_error', 'Upstream provider error.');
        return;
    }

    try {
        await deps.repo.settle({
            uid,
            periodKey,
            reservationId,
            actualMicroUsd: chargeMicroUsd,
            outcome: 'completed',
            nowMs: deps.nowMs(),
        });
    } catch {
        // The reaper converts the orphaned hold at its estimate (the
        // same charge), so the client response must not fail because
        // settlement failed after a successful upstream call.
        logger.error(`${label}: usage settle failed; reaper will convert hold`, {
            uid,
            reservationId,
        });
    }
    res.status(200).json(outcome.body);
}
