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
 * Keyring hygiene: an empty kid or secret is a misconfiguration, never
 * a usable key — an HMAC keyed with the empty string is computable by
 * anyone, so minting throws and verification fails closed with
 * `misconfigured` rather than ever signing or verifying with one.
 *
 * Replay: each assertion carries a unique `jti`; verification records
 * it in an AssertionReplayCache only after every other check passes,
 * so a failed verification never burns a jti. How strong the
 * at-most-once guarantee is depends on the cache implementation: the
 * in-memory cache below is process-local, so its guarantee holds only
 * within one process — after a restart, or against a second replica
 * with its own cache, a captured assertion can be presented again
 * until it expires (at most CAC_ASSERTION_TTL_MS after minting). A
 * deployment that needs at-most-once across processes must supply a
 * shared or durable AssertionReplayCache.
 */

export const CAC_ASSERTION_AUDIENCE = 'cac-daemon';
export const CAC_ASSERTION_TTL_MS = 5 * 60 * 1000;
/**
 * Clock-skew allowance applied to the lifetime checks at verification:
 * an `iat` up to this far in the future is tolerated, and the accepted
 * `exp - iat` window may exceed CAC_ASSERTION_TTL_MS by this much.
 */
export const CAC_ASSERTION_CLOCK_SKEW_MS = 60 * 1000;
export const CAC_ASSERTION_HEADER_NAME = 'x-cac-tenant-assertion';

export interface AssertionKey {
    kid: string;
    secret: string;
}

export interface AssertionKeyring {
    current: AssertionKey;
    previous?: AssertionKey;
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
 * Fails closed on an unusable keyring: every key present (current, and
 * previous when configured) must carry a non-empty kid and a non-empty
 * secret. Minting surfaces this as a thrown configuration error;
 * verification maps it to the `misconfigured` failure.
 */
function assertUsableKeyring(keyring: AssertionKeyring): void {
    const keys: Array<['current' | 'previous', AssertionKey | undefined]> = [
        ['current', keyring?.current],
        ['previous', keyring?.previous],
    ];
    for (const [role, key] of keys) {
        if (key === undefined && role === 'previous') {
            continue;
        }
        if (
            !key ||
            typeof key.kid !== 'string' ||
            key.kid.trim().length === 0 ||
            typeof key.secret !== 'string' ||
            key.secret.trim().length === 0
        ) {
            throw new Error(
                `CAC assertion keyring: the ${role} key must have a non-empty kid and secret`,
            );
        }
    }
}

function keyringIsUsable(keyring: AssertionKeyring): boolean {
    try {
        assertUsableKeyring(keyring);
        return true;
    } catch {
        return false;
    }
}

/**
 * Builds a token from an explicit header kid and payload under an
 * explicit secret. `mintTenantAssertion` is the only production caller;
 * tests that need tokens mint would never produce (wrong audiences,
 * expired windows) craft them with their own fixture signer instead of
 * reaching into this module.
 */
function createAssertionToken(
    header: { kid: string },
    payload: Record<string, unknown>,
    secret: string,
): string {
    const encodedHeader = Buffer.from(
        JSON.stringify({ alg: 'HS256', typ: 'cac-assertion', kid: header.kid }),
        'utf8',
    ).toString('base64url');
    const encodedPayload = Buffer.from(JSON.stringify(payload), 'utf8').toString('base64url');
    const signingInput = `${encodedHeader}.${encodedPayload}`;
    return `${signingInput}.${sign(signingInput, secret).toString('base64url')}`;
}

/**
 * Mints an assertion for `tenantUid` under the keyring's current key,
 * valid from `nowMs` until `nowMs + CAC_ASSERTION_TTL_MS`. The caller
 * supplies the `jti` (the gateway uses a random UUID) so uniqueness is
 * the caller's explicit responsibility.
 *
 * Throws when the keyring is misconfigured (an empty kid or secret on
 * any configured key): minting with an empty secret would produce
 * assertions anyone can forge.
 */
export function mintTenantAssertion(params: {
    tenantUid: string;
    keyring: AssertionKeyring;
    nowMs: number;
    jti: string;
}): string {
    assertUsableKeyring(params.keyring);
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
 * burn a jti. The strength of the at-most-once guarantee is whatever
 * the implementation's storage gives it — see
 * InMemoryAssertionReplayCache for the process-local case.
 */
export interface AssertionReplayCache {
    checkAndRecord(jti: string, expMs: number, nowMs: number): boolean;
}

/**
 * Process-local replay cache: jtis live in this process's memory only.
 * Suitable for tests, single-process doubles, and a single-process
 * daemon. It does NOT survive a restart and is NOT shared across
 * replicas, so within an assertion's remaining lifetime a captured
 * token can be replayed once per fresh process. Entries are pruned
 * lazily on each call once their token would be expired anyway (an
 * expired token fails the expiry check before replay is consulted, so
 * retaining it longer would buy nothing).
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
    | 'misconfigured'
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

/**
 * Verifies a tenant assertion in a fixed order: keyring sanity,
 * structural parse (including the `typ` header), kid lookup (current
 * key, then previous), constant-time signature check, audience,
 * expiry, lifetime bounds, replay. Returns the resolved tenant uid on
 * success or a typed failure code; never throws on bad input.
 *
 * The lifetime bounds mirror what minting guarantees: `iat` may not be
 * in the future beyond CAC_ASSERTION_CLOCK_SKEW_MS, `iat` may not be
 * after `exp`, and the `exp - iat` window may not exceed
 * CAC_ASSERTION_TTL_MS plus the skew allowance. Violations report as
 * `expired` — the token's lifetime is not one the verifier accepts.
 * A misconfigured keyring (empty kid or secret) fails closed as
 * `misconfigured` before the token is even parsed.
 */
export function verifyTenantAssertion(
    token: string,
    keyring: AssertionKeyring,
    replayCache: AssertionReplayCache,
    nowMs: number,
): VerifyAssertionResult {
    if (!keyringIsUsable(keyring)) {
        return { ok: false, code: 'misconfigured' };
    }

    // Structural parse: exactly three base64url segments, header and
    // payload decoding to JSON records, HS256 only, the expected typ,
    // and every required claim present with the right type. Anything
    // else is malformed — verification never throws on bad input.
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
        header.typ !== 'cac-assertion' ||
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

    // Lifetime bounds, enforced on the verifier side because minting's
    // invariants are no protection against a token minted elsewhere
    // with a valid key: a far-future exp would otherwise pin the jti
    // in the replay cache for years.
    if (
        payload.iat > nowMs + CAC_ASSERTION_CLOCK_SKEW_MS ||
        payload.iat > payload.exp ||
        payload.exp - payload.iat > CAC_ASSERTION_TTL_MS + CAC_ASSERTION_CLOCK_SKEW_MS
    ) {
        return { ok: false, code: 'expired' };
    }

    // Replay is checked last, and only here: a token that failed any
    // earlier check must not burn its jti.
    if (!replayCache.checkAndRecord(payload.jti, payload.exp, nowMs)) {
        return { ok: false, code: 'replayed' };
    }

    return { ok: true, tenantUid: payload.sub, jti: payload.jti };
}
