import { createHmac, timingSafeEqual } from 'node:crypto';

/**
 * ENC-1030 / ENC-1031: signed tenant assertions for the CAC gateway.
 *
 * The gateway verifies the caller's Firebase ID token and resolves the
 * tenant as the verified uid — tenant identity never comes from the
 * request. To convey that resolution to the CAC daemon it mints one of
 * these short-lived assertions per call and sends it in the
 * `x-cac-tenant-assertion` header alongside the daemon's transport
 * bearer. The daemon (ENC-1031) verifies the assertion with the shared
 * keyring before trusting the tenant for the call.
 *
 * Token format: three base64url segments `header.payload.signature`
 * (JWT-shaped, hand-rolled over node:crypto HMAC-SHA256 — no JWT
 * dependency). The header is `{alg: 'HS256', typ: 'cac-assertion', kid}`;
 * the payload is `{sub, aud, iat, exp, jti}` where `sub` is the tenant
 * uid. NOTE: `iat`/`exp` are MILLISECONDS since epoch, not the seconds
 * JWT convention — the rest of this codebase works in `nowMs`
 * everywhere, and both sides of this contract are ours.
 *
 * Key rotation: the keyring carries a `current` key (used for minting)
 * and an optional `previous` key (verify-only), so a secret rotation
 * overlaps cleanly — tokens minted just before the flip keep verifying
 * until they expire, which is at most CAC_ASSERTION_TTL_MS later.
 *
 * Replay: each assertion carries a unique `jti`; verification records
 * it in an AssertionReplayCache only after every other check passes, so
 * a failed verification never burns a jti and one assertion can be
 * presented exactly once.
 */

export const CAC_ASSERTION_AUDIENCE = 'cac-daemon';
export const CAC_ASSERTION_TTL_MS = 5 * 60 * 1000;
export const CAC_ASSERTION_HEADER_NAME = 'x-cac-tenant-assertion';

export interface AssertionKey {
    kid: string;
    secret: string;
}

export interface AssertionKeyring {
    current: AssertionKey;
    previous?: AssertionKey;
}

function base64UrlEncode(data: string | Buffer): string {
    const buffer = typeof data === 'string' ? Buffer.from(data, 'utf8') : data;
    return buffer
        .toString('base64')
        .replace(/\+/g, '-')
        .replace(/\//g, '_')
        .replace(/=+$/, '');
}

const BASE64URL_SEGMENT = /^[A-Za-z0-9_-]+$/;

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * Decodes one base64url segment as a JSON object. Returns undefined for
 * anything that is not well-formed base64url carrying a JSON record —
 * callers map that to the `malformed` failure.
 */
function parseJsonSegment(segment: string): Record<string, unknown> | undefined {
    if (!BASE64URL_SEGMENT.test(segment)) {
        return undefined;
    }
    try {
        const parsed: unknown = JSON.parse(Buffer.from(segment, 'base64url').toString('utf8'));
        return isRecord(parsed) ? parsed : undefined;
    } catch {
        return undefined;
    }
}

function sign(signingInput: string, secret: string): Buffer {
    return createHmac('sha256', secret).update(signingInput, 'utf8').digest();
}

/**
 * Low-level signer: builds a token from an explicit header kid and
 * payload under an explicit secret. `mintTenantAssertion` is the
 * production entry point; this exists so tests (and the daemon side's
 * fixtures) can craft tokens with arbitrary claims — wrong audiences,
 * expired windows, foreign kids — that mint would never produce.
 */
export function createAssertionToken(
    header: { kid: string },
    payload: Record<string, unknown>,
    secret: string,
): string {
    const encodedHeader = base64UrlEncode(
        JSON.stringify({ alg: 'HS256', typ: 'cac-assertion', kid: header.kid }),
    );
    const encodedPayload = base64UrlEncode(JSON.stringify(payload));
    const signingInput = `${encodedHeader}.${encodedPayload}`;
    return `${signingInput}.${base64UrlEncode(sign(signingInput, secret))}`;
}

/**
 * Mints an assertion for `tenantUid` under the keyring's current key,
 * valid from `nowMs` until `nowMs + CAC_ASSERTION_TTL_MS`. The caller
 * supplies the `jti` (the gateway uses a random UUID) so uniqueness is
 * the caller's explicit responsibility.
 */
export function mintTenantAssertion(params: {
    tenantUid: string;
    keyring: AssertionKeyring;
    nowMs: number;
    jti: string;
}): string {
    return createAssertionToken(
        { kid: params.keyring.current.kid },
        {
            sub: params.tenantUid,
            aud: CAC_ASSERTION_AUDIENCE,
            iat: params.nowMs,
            exp: params.nowMs + CAC_ASSERTION_TTL_MS,
            jti: params.jti,
        },
        params.keyring.current.secret,
    );
}

/**
 * Replay guard for assertion verification. `checkAndRecord` returns
 * true when the jti is fresh (and records it until `expMs`), false when
 * it was already recorded and is still unexpired. Verification calls it
 * only after every other check has passed, so failed attempts never
 * burn a jti.
 */
export interface AssertionReplayCache {
    checkAndRecord(jti: string, expMs: number, nowMs: number): boolean;
}

/**
 * Process-local replay cache. Entries are pruned lazily on each call
 * once their token would be expired anyway (an expired token fails the
 * expiry check before replay is consulted, so retaining it longer
 * would buy nothing).
 */
export class InMemoryAssertionReplayCache implements AssertionReplayCache {
    private readonly recorded = new Map<string, number>();

    checkAndRecord(jti: string, expMs: number, nowMs: number): boolean {
        for (const [recordedJti, recordedExpMs] of this.recorded) {
            if (recordedExpMs <= nowMs) {
                this.recorded.delete(recordedJti);
            }
        }
        if (this.recorded.has(jti)) {
            return false;
        }
        this.recorded.set(jti, expMs);
        return true;
    }
}

export type AssertionVerifyErrorCode =
    | 'malformed'
    | 'unknown_kid'
    | 'bad_signature'
    | 'expired'
    | 'wrong_audience'
    | 'replayed';

export type VerifyAssertionResult =
    | { ok: true; tenantUid: string; jti: string }
    | { ok: false; code: AssertionVerifyErrorCode };

function lookupKey(keyring: AssertionKeyring, kid: string): AssertionKey | undefined {
    if (keyring.current.kid === kid) {
        return keyring.current;
    }
    if (keyring.previous && keyring.previous.kid === kid) {
        return keyring.previous;
    }
    return undefined;
}

function verifyAssertion(
    token: string,
    keyring: AssertionKeyring,
    replayCache: AssertionReplayCache,
    nowMs: number,
): VerifyAssertionResult {
    // Structural parse: exactly three base64url segments, header and
    // payload decoding to JSON records, HS256 only, and every required
    // claim present with the right type. Anything else is malformed —
    // verification never throws on bad input.
    if (typeof token !== 'string') {
        return { ok: false, code: 'malformed' };
    }
    const segments = token.split('.');
    if (segments.length !== 3) {
        return { ok: false, code: 'malformed' };
    }
    const [encodedHeader, encodedPayload, encodedSignature] = segments;
    const header = parseJsonSegment(encodedHeader);
    const payload = parseJsonSegment(encodedPayload);
    if (!header || !payload || !BASE64URL_SEGMENT.test(encodedSignature)) {
        return { ok: false, code: 'malformed' };
    }
    if (
        header.alg !== 'HS256' ||
        typeof header.kid !== 'string' ||
        header.kid.length === 0 ||
        typeof payload.sub !== 'string' ||
        payload.sub.length === 0 ||
        typeof payload.aud !== 'string' ||
        typeof payload.iat !== 'number' ||
        !Number.isFinite(payload.iat) ||
        typeof payload.exp !== 'number' ||
        !Number.isFinite(payload.exp) ||
        typeof payload.jti !== 'string' ||
        payload.jti.length === 0
    ) {
        return { ok: false, code: 'malformed' };
    }

    const key = lookupKey(keyring, header.kid);
    if (!key) {
        return { ok: false, code: 'unknown_kid' };
    }

    const expectedSignature = sign(`${encodedHeader}.${encodedPayload}`, key.secret);
    const presentedSignature = Buffer.from(encodedSignature, 'base64url');
    if (
        presentedSignature.length !== expectedSignature.length ||
        !timingSafeEqual(presentedSignature, expectedSignature)
    ) {
        return { ok: false, code: 'bad_signature' };
    }

    if (payload.aud !== CAC_ASSERTION_AUDIENCE) {
        return { ok: false, code: 'wrong_audience' };
    }

    if (payload.exp <= nowMs) {
        return { ok: false, code: 'expired' };
    }

    // Replay is checked last, and only here: a token that failed any
    // earlier check must not burn its jti.
    if (!replayCache.checkAndRecord(payload.jti, payload.exp, nowMs)) {
        return { ok: false, code: 'replayed' };
    }

    return { ok: true, tenantUid: payload.sub, jti: payload.jti };
}

export interface VerifyTenantAssertionParams {
    assertion: string;
    keyring: AssertionKeyring;
    replayCache: AssertionReplayCache;
    nowMs: number;
}

export function verifyTenantAssertion(
    token: string,
    keyring: AssertionKeyring,
    replayCache: AssertionReplayCache,
    nowMs: number,
): VerifyAssertionResult;
export function verifyTenantAssertion(
    params: VerifyTenantAssertionParams,
): VerifyAssertionResult & { sub?: string };
/**
 * Verifies a tenant assertion in a fixed order: structural parse, kid
 * lookup (current key, then previous), constant-time signature check,
 * audience, expiry, replay. Returns the resolved tenant uid on success
 * or a typed failure code; never throws on bad input.
 *
 * The options-object overload (returning the claims' `sub` alongside
 * the result) exists for the ENC-1031 daemon-side call shape, which
 * passes its inputs as one params object.
 */
export function verifyTenantAssertion(
    tokenOrParams: string | VerifyTenantAssertionParams,
    keyring?: AssertionKeyring,
    replayCache?: AssertionReplayCache,
    nowMs?: number,
): VerifyAssertionResult & { sub?: string } {
    if (typeof tokenOrParams === 'string') {
        return verifyAssertion(
            tokenOrParams,
            keyring as AssertionKeyring,
            replayCache as AssertionReplayCache,
            nowMs as number,
        );
    }
    const result = verifyAssertion(
        tokenOrParams.assertion,
        tokenOrParams.keyring,
        tokenOrParams.replayCache,
        tokenOrParams.nowMs,
    );
    return result.ok ? { ...result, sub: result.tenantUid } : result;
}
