import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { ENTITLEMENT_REQUIRED_MESSAGE } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    CallableRateLimitPolicy,
    INFERENCE_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    rawBodyFromRequest,
    rejectGateRejection,
    runHttpProxyGate,
} from '../security/httpProxyGuard';
import {
    byokKmsKey,
    byokKmsKeyring,
    createGcpKmsEnvelopeClient,
    KmsEnvelopeClient,
} from './byokKms';
import { isOpenAiApiMode, OpenAiApiMode } from './byokProviderMatrix';
import { ByokVaultStore, createFirestoreByokVaultStore } from './byokVaultStore';

/** Shared BYOK plumbing for the vault handlers and the proxy (ENC-1159). */

export function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * Shared non-negative finite number check (ENC-1044): returns the
 * value when it is a finite number >= 0, else undefined. One helper
 * for the roster parser, the live catalog, and the proxy settle path.
 */
export function nonNegativeFiniteNumber(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isFinite(value) && value >= 0 ? value : undefined;
}

export function trimmedNonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

export function bearerAuthHeaders(apiKey: string | undefined): Record<string, string> | undefined {
    const trimmed = trimmedNonEmptyString(apiKey);
    return trimmed ? { Authorization: `Bearer ${trimmed}` } : undefined;
}

export const MAX_BYOK_API_KEY_CHARS = 1024;
// ASCII control chars (incl. DEL) or any whitespace inside the trimmed key.
const INVALID_BYOK_API_KEY_CHARS = /[\s\u0000-\u001f\u007f]/;

/**
 * Shared BYOK key validation (enroll + typed discovery, ENC-1035):
 * returns the trimmed key, or undefined when the value is not a
 * string, is empty after trim, exceeds 1024 chars, or contains any
 * whitespace/control character.
 */
export function trimmedValidByokApiKey(value: unknown): string | undefined {
    if (typeof value !== 'string') {
        return undefined;
    }
    const trimmed = value.trim();
    if (
        trimmed.length === 0 ||
        trimmed.length > MAX_BYOK_API_KEY_CHARS ||
        INVALID_BYOK_API_KEY_CHARS.test(trimmed)
    ) {
        return undefined;
    }
    return trimmed;
}

/**
 * A request field that can be absent, explicitly cleared (`null` or a
 * blank string), set to a raw value, or invalid. Shared by enroll,
 * metadata update, and discovery so the clearing semantics stay one
 * rule: clearing a custom base URL means "use the canonical upstream",
 * clearing an API mode means "unset, i.e. the routing default" (ENC-1499).
 */
export type ClearableFieldParse<T> =
    | { kind: 'absent' }
    | { kind: 'cleared' }
    | { kind: 'set'; value: T }
    | { kind: 'invalid' };

export function parseClearableStringField(value: unknown): ClearableFieldParse<string> {
    if (value === undefined) {
        return { kind: 'absent' };
    }
    if (value === null) {
        return { kind: 'cleared' };
    }
    if (typeof value !== 'string') {
        return { kind: 'invalid' };
    }
    return value.trim() === '' ? { kind: 'cleared' } : { kind: 'set', value };
}

export function parseOpenAiApiModeField(value: unknown): ClearableFieldParse<OpenAiApiMode> {
    const parsed = parseClearableStringField(value);
    if (parsed.kind !== 'set') {
        return parsed;
    }
    const trimmed = parsed.value.trim();
    return isOpenAiApiMode(trimmed) ? { kind: 'set', value: trimmed } : { kind: 'invalid' };
}

export const MAX_BYOK_LABEL_CHARS = 80;

export type ByokLabelFieldParse =
    | { kind: 'absent' }
    | { kind: 'value'; label: string }
    | { kind: 'invalid' };

/**
 * The one label rule for enroll and metadata update (ENC-1499): absent
 * stays absent, `null` clears to empty, a string over the cap is
 * invalid. Non-string non-null values are invalid on update
 * (`invalidNonString: true`) and coerce to empty on enroll, preserving
 * each handler's prior contract.
 */
export function parseByokLabelField(
    value: unknown,
    invalidNonString: boolean,
): ByokLabelFieldParse {
    if (value === undefined) {
        return { kind: 'absent' };
    }
    if (value === null) {
        return { kind: 'value', label: '' };
    }
    if (typeof value !== 'string') {
        return invalidNonString ? { kind: 'invalid' } : { kind: 'value', label: '' };
    }
    return value.length > MAX_BYOK_LABEL_CHARS
        ? { kind: 'invalid' }
        : { kind: 'value', label: value };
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

export interface ByokGateOptions {
    rateLimitPolicy?: CallableRateLimitPolicy;
    onRateLimited?: (bucket: string) => void;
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
    options?: ByokGateOptions,
): Promise<string | undefined> {
    const policy = options?.rateLimitPolicy ?? INFERENCE_PROXY_RATE_LIMIT;
    const gate = await runHttpProxyGate({
        authorization: req.headers.authorization,
        verifyIdToken: deps.verifyIdToken,
        assertEntitled: deps.assertEntitled,
        rateLimiter: {
            assertAndRecord: (gateUid, nowMs) =>
                deps.rateLimiter.assertAndRecord(gateUid, policy, nowMs),
        },
        nowMs: deps.nowMs,
    });
    if (gate.ok) {
        return gate.uid;
    }
    // ENC-1327: carry the gate's refusal classification into the log
    // via the shared helper, so a refused BYOK/fal-catalog call is
    // diagnosable from logs alone. Hook order is warn, then the
    // rate-limit metric, then the send.
    rejectGateRejection(
        res,
        gate,
        {
            unauthenticated: messages.unauthenticated,
            'permission-denied': ENTITLEMENT_REQUIRED_MESSAGE,
            'resource-exhausted': messages.rateLimited,
        },
        {
            log: (fields) => logger.warn('byok gate: rejected', fields),
            onRateLimited: () => options?.onRateLimited?.(policy.bucket),
        },
    );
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
