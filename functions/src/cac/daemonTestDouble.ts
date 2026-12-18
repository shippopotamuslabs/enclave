import { createHash, timingSafeEqual } from 'node:crypto';
import {
    AssertionKeyring,
    AssertionReplayCache,
    InMemoryAssertionReplayCache,
    verifyTenantAssertion,
} from './tenantAssertion';

/**
 * ENC-1031 test double: a stand-in for the CAC daemon's verification
 * side, used by the ENC-1030 gateway tests in place of a real daemon.
 *
 * It implements the daemon's side of the assertion contract exactly:
 * the transport bearer must match, the `x-cac-tenant-assertion` value
 * must verify against the shared keyring (signature, audience, expiry,
 * replay), and the tenant for the call is whatever the assertion's
 * `sub` resolves to — the request body is never consulted for identity.
 * That last point is the contract the gateway relies on: the gateway is
 * the trust boundary, and this double pins that the daemon trusts the
 * assertion alone.
 *
 * Accepted calls are recorded in `calls` (resolved tenant + body as
 * presented); assertion failures are recorded in `securityEvents` by
 * error name so tests can assert the daemon noticed.
 *
 * Unless a caller supplies its own replay cache, the double uses the
 * process-local InMemoryAssertionReplayCache, so its replay guarantee
 * is per-double-instance — the same limitation a single-process daemon
 * has, and not a cross-process at-most-once promise.
 */

export interface DaemonDoubleRequest {
    authorization?: string;
    assertion?: string;
    body: unknown;
}

export interface DaemonDoubleResponse {
    status: number;
    body?: unknown;
}

export interface CacDaemonTestDoubleDeps {
    transportBearer: string;
    keyring: AssertionKeyring;
    replayCache?: AssertionReplayCache;
    // Clock function returning milliseconds since epoch; tests pin
    // time by passing a function that returns a fixed instant.
    nowMs?: () => number;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * Constant-time bearer comparison: both sides are hashed to fixed-size
 * SHA-256 digests first so timingSafeEqual never leaks length, matching
 * how the assertion signature itself is compared.
 */
function bearerMatches(presented: string | undefined, expectedBearer: string): boolean {
    if (typeof presented !== 'string' || presented.length === 0) {
        return false;
    }
    const presentedDigest = createHash('sha256').update(presented, 'utf8').digest();
    const expectedDigest = createHash('sha256')
        .update(`Bearer ${expectedBearer}`, 'utf8')
        .digest();
    return timingSafeEqual(presentedDigest, expectedDigest);
}

export class CacDaemonTestDouble {
    readonly calls: Array<{ tenantUid: string; body: unknown }> = [];
    readonly securityEvents: string[] = [];

    private readonly transportBearer: string;
    private readonly keyring: AssertionKeyring;
    private readonly replayCache: AssertionReplayCache;
    private readonly nowMs: () => number;

    constructor(deps: CacDaemonTestDoubleDeps) {
        this.transportBearer = deps.transportBearer;
        this.keyring = deps.keyring;
        this.replayCache = deps.replayCache ?? new InMemoryAssertionReplayCache();
        this.nowMs = deps.nowMs ?? Date.now;
    }

    lastResolvedTenant(): string | undefined {
        return this.calls.length > 0
            ? this.calls[this.calls.length - 1].tenantUid
            : undefined;
    }

    handle(req: DaemonDoubleRequest): DaemonDoubleResponse {
        if (!bearerMatches(req.authorization, this.transportBearer)) {
            return { status: 401, body: { error: 'unauthorized: mcp token required' } };
        }
        if (!req.assertion) {
            this.securityEvents.push('assertion_missing');
            return { status: 401, body: { error: 'assertion_missing' } };
        }
        const verified = verifyTenantAssertion(
            req.assertion,
            this.keyring,
            this.replayCache,
            this.nowMs(),
        );
        if (!verified.ok) {
            const event = `assertion_${verified.code}`;
            this.securityEvents.push(event);
            return { status: 401, body: { error: event } };
        }

        const tenantUid = verified.tenantUid;
        this.calls.push({ tenantUid, body: req.body });

        // A JSON-RPC notification (a record with no `id`) is accepted
        // with no response body, mirroring MCP over HTTP.
        if (isRecord(req.body) && !('id' in req.body)) {
            return { status: 202 };
        }
        const body = isRecord(req.body) ? req.body : undefined;
        return {
            status: 200,
            body: {
                jsonrpc: '2.0',
                id: body?.id ?? null,
                result: {
                    tenant: tenantUid,
                    method: typeof body?.method === 'string' ? body.method : null,
                },
            },
        };
    }
}
