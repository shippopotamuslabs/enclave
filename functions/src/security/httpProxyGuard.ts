/**
 * Shared gate helpers for Gen2 `onRequest` HTTP proxies (otelProxy,
 * inferenceProxy): Bearer-token parsing, raw-body extraction, HttpsError
 * code reading, and the verify → entitle → rate-limit sequence. Each proxy
 * maps the gate outcome to its own response vocabulary; observable
 * per-proxy check order is preserved by running structural validation
 * before this gate.
 */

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

export type HttpProxyGateRejectionCode =
    | 'unauthenticated'
    | 'permission-denied'
    | 'resource-exhausted';

export type HttpProxyGateOutcome =
    | { ok: true; uid: string }
    | { ok: false; code: HttpProxyGateRejectionCode };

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
 * rejections return `{ ok: false, code }`; unexpected dependency errors
 * (non-`permission-denied` entitlement failures, non-`resource-exhausted`
 * rate-limit failures) propagate to the caller unchanged.
 */
export async function runHttpProxyGate(deps: HttpProxyGateDeps): Promise<HttpProxyGateOutcome> {
    const authorization = Array.isArray(deps.authorization)
        ? deps.authorization[0]
        : deps.authorization;
    const idToken = parseBearerToken(authorization);
    if (idToken === null) {
        return { ok: false, code: 'unauthenticated' };
    }
    let uid: string;
    try {
        uid = (await deps.verifyIdToken(idToken)).uid;
    } catch {
        return { ok: false, code: 'unauthenticated' };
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
