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

const GATE_REJECTION_STATUSES: Record<HttpProxyGateRejectionCode, number> = {
    unauthenticated: 401,
    'permission-denied': 403,
    'resource-exhausted': 429,
};

/** The HTTP status every proxy sends for a gate rejection code. */
function gateRejectionStatus(code: HttpProxyGateRejectionCode): number {
    return GATE_REJECTION_STATUSES[code];
}

/**
 * The shared gate-rejection log fields (ENC-1327): status, gateCode,
 * reason (the unauthenticated reason, else the gate code), and
 * authErrorCode only when present. Bounded enum/code values only;
 * never token material. Call-site extras come first.
 */
export interface GateRejectionLogFields {
    status: number;
    gateCode: HttpProxyGateRejectionCode;
    reason: string;
    authErrorCode?: string;
}

function gateRejectionLogFields<E extends Record<string, unknown>>(
    gate: HttpProxyGateRejection,
    extra?: E,
): GateRejectionLogFields & E {
    const fields: GateRejectionLogFields = {
        status: gateRejectionStatus(gate.code),
        gateCode: gate.code,
        reason: gate.code === 'unauthenticated' ? gate.reason : gate.code,
        ...(gate.code === 'unauthenticated' && gate.authErrorCode
            ? { authErrorCode: gate.authErrorCode }
            : {}),
    };
    return Object.assign({}, extra, fields);
}

export type GateRejectionErrorCode = 'unauthenticated' | 'entitlement_required' | 'rate_limited';

const GATE_REJECTION_ERROR_CODES: Record<HttpProxyGateRejectionCode, GateRejectionErrorCode> = {
    unauthenticated: 'unauthenticated',
    'permission-denied': 'entitlement_required',
    'resource-exhausted': 'rate_limited',
};

export interface GateRejectionError {
    status: number;
    errorCode: GateRejectionErrorCode;
    message: string;
}

/**
 * Maps a gate rejection to its wire error (ENC-1327): the status
 * derived once for the log fields, the fixed error code per gate
 * code, and the site-supplied message per gate code
 * (byte-identical to the former per-site three-way branches).
 */
function gateRejectionError(
    gate: HttpProxyGateRejection,
    messages: Record<HttpProxyGateRejectionCode, string>,
    status: number,
): GateRejectionError {
    return {
        status,
        errorCode: GATE_REJECTION_ERROR_CODES[gate.code],
        message: messages[gate.code],
    };
}

export interface GateRejectionDescription<E extends Record<string, unknown> = Record<string, unknown>>
    extends GateRejectionError {
    logFields: GateRejectionLogFields & E;
}

/**
 * The one combined gate-rejection lookup (ENC-1327): the log fields
 * are built once, and the wire status/error code/message come from
 * that same derivation, so a site cannot log one status and send
 * another. Call-site extras come first in `logFields` and cannot
 * override the gate fields.
 */
export function describeGateRejection<E extends Record<string, unknown> = Record<string, unknown>>(
    gate: HttpProxyGateRejection,
    messages: Record<HttpProxyGateRejectionCode, string>,
    extra?: E,
): GateRejectionDescription<E> {
    const logFields = gateRejectionLogFields(gate, extra);
    return {
        ...gateRejectionError(gate, messages, logFields.status),
        logFields,
    };
}

export interface HttpProxyGateDeps {
    authorization: string | string[] | undefined;
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: {
        assertAndRecord(uid: string, nowMs: number): Promise<void>;
    };
    nowMs: () => number;
}

/**
 * Runs the shared proxy gate in order: Bearer-token presence, ID-token
 * verification, entitlement assert, per-user rate limit. Expected
 * rejections return a discriminated `{ ok: false, code, ... }` outcome;
 * unexpected dependency errors (non-`permission-denied` entitlement failures,
 * non-`resource-exhausted` rate-limit failures) propagate unchanged.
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
        throw error;
    }

    try {
        await deps.rateLimiter.assertAndRecord(uid, deps.nowMs());
    } catch (error) {
        if (httpErrorCode(error) === 'resource-exhausted') {
            return { ok: false, code: 'resource-exhausted' };
        }
        throw error;
    }

    return { ok: true, uid };
}
