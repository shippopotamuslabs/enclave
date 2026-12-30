/**
 * Shared gate helpers for Gen2 `onRequest` HTTP proxies (otelProxy,
 * inferenceProxy, cacGateway): Bearer-token parsing, raw-body extraction,
 * HttpsError code reading, and the verify → entitle → rate-limit
 * sequence. Each proxy maps the gate outcome to its own response
 * vocabulary; observable per-proxy check order is preserved by running
 * structural validation before this gate.
 *
 * This module also carries the shared transport contract for those
 * proxies — the HttpProxyRequestLike/HttpProxyResponseLike shapes and
 * the generic sendError — so each proxy keeps only its own error-code
 * vocabulary in its contract module instead of copying the shapes.
 */

import * as admin from 'firebase-admin';

/**
 * The one production ID-token verifier for the HTTP proxies:
 * revocation-checked (the `true` argument), so a revoked token is
 * refused by every proxy. Single-sourced here (ENC-1041) so the
 * revocation policy cannot drift between composition roots again.
 */
export async function verifyIdTokenRevocationChecked(idToken: string): Promise<{ uid: string }> {
    const decoded = await admin.auth().verifyIdToken(idToken, true);
    return { uid: decoded.uid };
}

export function parseBearerToken(authorization: string | undefined): string | null {
    if (!authorization) {
        return null;
    }
    const match = /^Bearer\s+(.+)$/i.exec(authorization.trim());
    const token = match?.[1]?.trim();
    return token && token.length > 0 ? token : null;
}

/**
 * Extracts the raw request body for forwarding: the untouched bytes when
 * available, else a serialized fallback for string/object bodies.
 */
export function rawBodyFromRequest(req: { rawBody?: unknown; body?: unknown }): Buffer {
    if (Buffer.isBuffer(req.rawBody)) {
        return req.rawBody;
    }
    if (Buffer.isBuffer(req.body)) {
        return req.body;
    }
    if (typeof req.body === 'string') {
        return Buffer.from(req.body);
    }
    if (req.body !== undefined && req.body !== null) {
        return Buffer.from(JSON.stringify(req.body));
    }
    return Buffer.alloc(0);
}

export function httpErrorCode(error: unknown): string | undefined {
    return (error as { code?: string } | null | undefined)?.code;
}

/**
 * The request shape every Gen2 HTTP proxy handler consumes: the subset
 * of the Express request the handlers and their tests rely on. Proxy
 * contracts narrow nothing here; per-proxy differences live in headers
 * and query handling inside each handler.
 */
export interface HttpProxyRequestLike {
    method?: string;
    headers: Record<string, string | string[] | undefined>;
    query?: Record<string, unknown>;
    body?: unknown;
    rawBody?: unknown;
}

/** The response shape paired with HttpProxyRequestLike. */
export interface HttpProxyResponseLike {
    status(code: number): HttpProxyResponseLike;
    json(body: unknown): void;
    /** Optional (ENC-1042): Express responses carry it; fakes may omit it. */
    setHeader?(name: string, value: string): void;
    writeHead(status: number, headers: Record<string, string>): void;
    write(chunk: Uint8Array | string): boolean;
    end(): void;
    on(event: string, listener: (...args: unknown[]) => void): void;
    headersSent: boolean;
}

/**
 * Sends the frozen proxy error body `{error:{code,message}}` unless the
 * response has already started. Each proxy passes a code from its own
 * contract vocabulary; the vocabulary stays per-proxy, the shape and
 * the headersSent guard are shared here.
 */
export function sendError(
    res: HttpProxyResponseLike,
    status: number,
    code: string,
    message: string,
): void {
    if (res.headersSent) {
        return;
    }
    res.status(status).json({ error: { code, message } });
}

export type HttpProxyGateRejectionCode =
    | 'unauthenticated'
    | 'permission-denied'
    | 'resource-exhausted';

export type UnauthenticatedReason = 'missing_bearer' | 'verify_failed';

export type HttpProxyGateOutcome =
    | { ok: true; uid: string }
    | { ok: false; code: 'unauthenticated'; reason: UnauthenticatedReason; authErrorCode?: string }
    | { ok: false; code: 'permission-denied' }
    | { ok: false; code: 'resource-exhausted' };

export type HttpProxyGateRejection = Extract<HttpProxyGateOutcome, { ok: false }>;

const GATE_REJECTION_WIRE: Record<
    HttpProxyGateRejectionCode,
    { status: number; errorCode: 'unauthenticated' | 'entitlement_required' | 'rate_limited' }
> = {
    unauthenticated: { status: 401, errorCode: 'unauthenticated' },
    'permission-denied': { status: 403, errorCode: 'entitlement_required' },
    'resource-exhausted': { status: 429, errorCode: 'rate_limited' },
};

/**
 * The one direct gate-rejection lookup (ENC-1327): computes the
 * status once, then builds the log fields and the wire
 * status/errorCode/message from that same derivation, so a site
 * cannot log one status and send another. Callers supply all
 * three messages (Record<HttpProxyGateRejectionCode, string>);
 * this module stays import-free of entitlement. `logFields` is
 * the complete log meta: status, gateCode, reason (the
 * unauthenticated reason, else the gate code), and
 * authErrorCode only when present. Bounded enum/code values
 * only; never token material.
 */
export function describeGateRejection(
    gate: HttpProxyGateRejection,
    messages: Record<HttpProxyGateRejectionCode, string>,
) {
    const { status, errorCode } = GATE_REJECTION_WIRE[gate.code];
    const reason: UnauthenticatedReason | HttpProxyGateRejectionCode =
        gate.code === 'unauthenticated' ? gate.reason : gate.code;
    const logFields = {
        status,
        gateCode: gate.code,
        reason,
        ...(gate.code === 'unauthenticated' && gate.authErrorCode
            ? { authErrorCode: gate.authErrorCode }
            : {}),
    };
    return {
        status,
        errorCode,
        message: messages[gate.code],
        rateLimited: gate.code === 'resource-exhausted',
        logFields,
    };
}

/**
 * Logs a gate rejection via the caller's `log` hook, then sends the
 * mapped error. When `onRateLimited` is set, it runs after the log
 * and before the send, only for rate-limit rejections — the order
 * the BYOK gate has always used.
 */
export function rejectGateRejection(
    res: HttpProxyResponseLike,
    gate: HttpProxyGateRejection,
    messages: Record<HttpProxyGateRejectionCode, string>,
    hooks: {
        log: (logFields: ReturnType<typeof describeGateRejection>['logFields']) => void;
        onRateLimited?: () => void;
    },
): void {
    const d = describeGateRejection(gate, messages);
    hooks.log(d.logFields);
    if (d.rateLimited) {
        hooks.onRateLimited?.();
    }
    sendError(res, d.status, d.errorCode, d.message);
}

export type HttpProxyGateStage = 'verify' | 'entitle' | 'rate-limit';

/**
 * Thrown by `runHttpProxyGate` when a caller-supplied
 * `onUnexpectedError` hook handles an unexpected entitlement or
 * rate-limit failure. Carries the gate phase and the verified uid
 * (null before verification succeeds) so the caller can log and
 * respond with its own stage-specific vocabulary. Callers that do
 * not pass the hook never see this type: unexpected errors rethrow
 * bare, exactly as before.
 */
export class HttpProxyGateUnexpectedError extends Error {
    readonly stage: HttpProxyGateStage;
    readonly uid: string | null;
    readonly cause: unknown;

    constructor(stage: HttpProxyGateStage, uid: string | null, cause: unknown) {
        super(`http proxy gate: ${stage} failed unexpectedly`);
        this.name = 'HttpProxyGateUnexpectedError';
        this.stage = stage;
        this.uid = uid;
        this.cause = cause;
    }
}

export interface HttpProxyGateDeps {
    authorization: string | string[] | undefined;
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: {
        assertAndRecord(uid: string, nowMs: number): Promise<void>;
    };
    nowMs: () => number;
    /**
     * Optional (ENC-1327 round 14): called at each unexpected-error
     * rethrow site (entitle / rate-limit; verify failures are expected
     * 401 refusals and never reach it) with the gate stage, the
     * verified uid when known (else null), and the original error.
     * Return true to have `runHttpProxyGate` throw
     * `HttpProxyGateUnexpectedError` carrying stage+uid instead of
     * rethrowing the bare error; return false (or omit the hook) to
     * rethrow bare exactly as before.
     */
    onUnexpectedError?: (stage: HttpProxyGateStage, uid: string | null, error: unknown) => boolean;
}

/**
 * Runs the shared proxy gate in order: Bearer-token presence, ID-token
 * verification, entitlement assert, per-user rate limit. Expected
 * rejections return a discriminated `{ ok: false, code, ... }` outcome;
 * unexpected dependency errors (non-`permission-denied` entitlement failures,
 * non-`resource-exhausted` rate-limit failures) propagate unchanged,
 * unless `onUnexpectedError` handles them (see HttpProxyGateDeps).
 */
export async function runHttpProxyGate(deps: HttpProxyGateDeps): Promise<HttpProxyGateOutcome> {
    const authorization = Array.isArray(deps.authorization)
        ? deps.authorization[0]
        : deps.authorization;
    const idToken = parseBearerToken(authorization);
    if (idToken === null) {
        return { ok: false, code: 'unauthenticated', reason: 'missing_bearer' };
    }
    let uid: string;
    try {
        uid = (await deps.verifyIdToken(idToken)).uid;
    } catch (error) {
        const authErrorCode = httpErrorCode(error);
        return {
            ok: false,
            code: 'unauthenticated',
            reason: 'verify_failed',
            ...(typeof authErrorCode === 'string' && authErrorCode.length > 0
                ? { authErrorCode }
                : {}),
        };
    }

    try {
        await deps.assertEntitled(uid);
    } catch (error) {
        if (httpErrorCode(error) === 'permission-denied') {
            return { ok: false, code: 'permission-denied' };
        }
        if (deps.onUnexpectedError?.('entitle', uid, error) === true) {
            throw new HttpProxyGateUnexpectedError('entitle', uid, error);
        }
        throw error;
    }

    try {
        await deps.rateLimiter.assertAndRecord(uid, deps.nowMs());
    } catch (error) {
        if (httpErrorCode(error) === 'resource-exhausted') {
            return { ok: false, code: 'resource-exhausted' };
        }
        if (deps.onUnexpectedError?.('rate-limit', uid, error) === true) {
            throw new HttpProxyGateUnexpectedError('rate-limit', uid, error);
        }
        throw error;
    }

    return { ok: true, uid };
}
