import * as admin from 'firebase-admin';
import { CallableRateLimiter, INFERENCE_PROXY_RATE_LIMIT } from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    rawBodyFromRequest,
    runHttpProxyGate,
    sendError,
} from '../security/httpProxyGuard';
import {
    byokKmsKey,
    byokKmsKeyring,
    createGcpKmsEnvelopeClient,
    KmsEnvelopeClient,
} from './byokKms';
import { ByokVaultStore, createFirestoreByokVaultStore } from './byokVaultStore';

/** Shared BYOK plumbing for the vault handlers and the proxy (ENC-1159). */

export function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function parseRequestJson(
    req: HttpProxyRequestLike,
): Record<string, unknown> | undefined {
    const raw = rawBodyFromRequest(req);
    if (raw.byteLength === 0) {
        return undefined;
    }
    try {
        const parsed: unknown = JSON.parse(raw.toString('utf8'));
        return isRecord(parsed) ? parsed : undefined;
    } catch {
        return undefined;
    }
}

export interface ByokGateDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    nowMs: () => number;
}

export interface ByokGateMessages {
    unauthenticated: string;
    rateLimited: string;
}

/**
 * Shared 401/403/429 gate-response mapping. Returns the uid on success;
 * on rejection sends the mapped error and returns undefined.
 */
export async function runByokGate(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokGateDeps,
    messages: ByokGateMessages,
): Promise<string | undefined> {
    const gate = await runHttpProxyGate({
        authorization: req.headers.authorization,
        verifyIdToken: deps.verifyIdToken,
        assertEntitled: deps.assertEntitled,
        rateLimiter: {
            assertAndRecord: (gateUid, nowMs) =>
                deps.rateLimiter.assertAndRecord(gateUid, INFERENCE_PROXY_RATE_LIMIT, nowMs),
        },
        nowMs: deps.nowMs,
    });
    if (gate.ok) {
        return gate.uid;
    }
    if (gate.code === 'unauthenticated') {
        sendError(res, 401, 'unauthenticated', messages.unauthenticated);
    } else if (gate.code === 'permission-denied') {
        sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
    } else {
        sendError(res, 429, 'rate_limited', messages.rateLimited);
    }
    return undefined;
}

let defaultStore: ByokVaultStore | undefined;
let defaultKms: KmsEnvelopeClient | undefined;

export function getDefaultByokStore(): ByokVaultStore {
    defaultStore ??= createFirestoreByokVaultStore(admin.firestore());
    return defaultStore;
}

export function getDefaultByokKms(): KmsEnvelopeClient {
    const projectId = process.env.GCLOUD_PROJECT;
    if (!projectId) {
        throw new Error('GCLOUD_PROJECT is not set: cannot address the BYOK KMS key.');
    }
    defaultKms ??= createGcpKmsEnvelopeClient({
        projectId,
        keyring: byokKmsKeyring.value(),
        key: byokKmsKey.value(),
    });
    return defaultKms;
}
