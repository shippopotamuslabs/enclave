import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    enforceCallableRateLimit,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { KmsEnvelopeClient, openByokApiKey } from './byokKms';
import {
    getDefaultByokKms,
    getDefaultByokStore,
    isRecord,
    parseRequestJson,
    runByokGate,
} from './byokShared';
import { ByokVaultStore } from './byokVaultStore';
import {
    byokAuthHeader,
    BYOK_PROVIDER_MATRIX,
    isByokProviderId,
    isByokProxyPathAllowed,
} from './byokProviderMatrix';
import { LEDGER_API_SERVICE_ACCOUNT } from './usageLedgerApi';

/**
 * ENC-1159: BYOK-through-proxy execution.
 *
 * POST {credentialId, provider, path, body} from an entitled, signed-in
 * user (401 → 403 → 429 gates, shared proxy bucket). The vaulted key is
 * decrypted in-process only, forwarded to the provider's canonical base
 * URL with the provider's normal auth header, and the upstream response
 * streams back byte-identical (SSE passthrough). This path is NEVER
 * charged to the Provided allowance pool: the spend is the user's own
 * provider quota, so there is deliberately no usage-meter dependency
 * here — entitlement + rate limiting are the only gates (asserted in
 * tests). Upstream error status and body pass through untouched; the
 * key and request body are never logged. A client disconnect aborts the
 * upstream fetch.
 */

export const BYOK_PROXY_ERROR_CODES = [
    'unauthenticated',
    'entitlement_required',
    'rate_limited',
    'invalid_request',
    'credential_not_found',
    'method_not_allowed',
    'upstream_error',
    'internal',
] as const;
export type ByokProxyErrorCode = (typeof BYOK_PROXY_ERROR_CODES)[number];

/**
 * The no-charge guarantee is type-level: this dependency surface has no
 * usage/ledger/meter property, so BYOK execution cannot call a charging
 * hook. Adding any such member here is the change that would break it.
 */
export interface ByokProxyDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    store: ByokVaultStore;
    kms: KmsEnvelopeClient;
    upstreamFetch: typeof fetch;
    nowMs: () => number;
}

interface ValidatedByokProxyBody {
    credentialId: string;
    provider: keyof typeof BYOK_PROVIDER_MATRIX;
    path: string;
    body: Record<string, unknown>;
}

function validateByokProxyBody(
    callerBody: Record<string, unknown> | undefined,
): ValidatedByokProxyBody | undefined {
    if (!callerBody) {
        return undefined;
    }
    const { credentialId, provider, path, body } = callerBody;
    if (
        typeof credentialId !== 'string' ||
        credentialId.length === 0 ||
        !isByokProviderId(provider) ||
        typeof path !== 'string' ||
        !isRecord(body) ||
        !isByokProxyPathAllowed(provider, path)
    ) {
        return undefined;
    }
    return { credentialId, provider, path, body };
}

export async function handleByokProxyRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokProxyDeps,
): Promise<void> {
    const controller = new AbortController();
    let clientDisconnected = false;
    const onDisconnect = (): void => {
        clientDisconnected = true;
        controller.abort();
    };
    // Response close only: req "close" can fire as soon as the JSON body
    // is consumed on Gen2/Express (same reasoning as inferenceProxy).
    res.on('close', onDisconnect);
    res.on('error', onDisconnect);

    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }

    const uid = await runByokGate(req, res, deps, {
        unauthenticated: 'User must be logged in to use BYOK proxy.',
        rateLimited: 'BYOK proxy rate limit exceeded. Please try again later.',
    });
    if (uid === undefined) {
        return;
    }

    const validated = validateByokProxyBody(parseRequestJson(req));
    if (!validated) {
        sendError(res, 400, 'invalid_request', 'Invalid BYOK proxy request.');
        return;
    }

    try {
        const record = await deps.store.get(uid, validated.credentialId);
        if (!record || record.provider !== validated.provider) {
            sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
            return;
        }

        const apiKey = await openByokApiKey(deps.kms, record);
        const spec = BYOK_PROVIDER_MATRIX[validated.provider];
        let upstream: Response;
        try {
            upstream = await deps.upstreamFetch(`${spec.baseUrl}${validated.path}`, {
                method: 'POST',
                headers: {
                    ...spec.fixedHeaders,
                    ...byokAuthHeader(validated.provider, apiKey),
                    'Content-Type': 'application/json',
                },
                body: JSON.stringify(validated.body),
                redirect: 'manual',
                signal: controller.signal,
            });
        } catch (error) {
            if (clientDisconnected || controller.signal.aborted) {
                return;
            }
            throw error;
        }

        await forwardUpstream(upstream, res, () => clientDisconnected);
    } catch {
        if (clientDisconnected || controller.signal.aborted || res.headersSent) {
            return;
        }
        logger.error('byok proxy: unexpected error', { uid, provider: validated.provider });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

/**
 * Streams the upstream response back byte-identical. Non-2xx statuses
 * pass through with their body untouched (the provider's own error
 * vocabulary, not ours); only transport-level failures become our 500.
 */
async function forwardUpstream(
    upstream: Response,
    res: HttpProxyResponseLike,
    isDisconnected: () => boolean,
): Promise<void> {
    const headers: Record<string, string> = {};
    const contentType = upstream.headers.get('content-type');
    if (contentType) {
        headers['Content-Type'] = contentType;
    }
    res.writeHead(upstream.status, headers);

    if (!upstream.body) {
        res.end();
        return;
    }
    const reader = upstream.body.getReader();
    let drainResolve: (() => void) | undefined;
    const wakeOnDrain = (): void => {
        const resolve = drainResolve;
        drainResolve = undefined;
        resolve?.();
    };
    res.on('drain', wakeOnDrain);
    res.on('close', wakeOnDrain);
    res.on('error', wakeOnDrain);
    try {
        for (;;) {
            const { done, value } = await reader.read();
            if (done) {
                break;
            }
            if (value && value.byteLength > 0 && !isDisconnected()) {
                if (!res.write(value)) {
                    await new Promise<void>((resolve) => {
                        drainResolve = resolve;
                    });
                }
            }
            if (isDisconnected()) {
                break;
            }
        }
    } catch {
        // Client gone or upstream stream broke mid-flight: nothing more
        // can be sent; ending the response is the only move left.
    } finally {
        try {
            await reader.cancel();
        } catch {
            // Reader already settled; cancellation is best-effort.
        }
    }
    res.end();
}

function defaultByokProxyDeps(): ByokProxyDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) =>
                enforceCallableRateLimit(uid, policy, nowMs),
        },
        store: getDefaultByokStore(),
        kms: getDefaultByokKms(),
        upstreamFetch: fetch,
        nowMs: () => Date.now(),
    };
}

export const byokProxy = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        timeoutSeconds: 900,
        // Ledger SA: entitlement/vault reads + revocation checks, same
        // identity (and future KMS grant) as byokVault.
        serviceAccount: LEDGER_API_SERVICE_ACCOUNT,
    },
    async (req, res) => {
        await handleByokProxyRequest(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultByokProxyDeps(),
        );
    },
);
