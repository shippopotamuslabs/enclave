import * as admin from 'firebase-admin';
import { randomUUID } from 'node:crypto';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { defineSecret, defineString } from 'firebase-functions/params';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CAC_GATEWAY_RATE_LIMIT,
    CallableRateLimiter,
    enforceCallableRateLimit,
} from '../security/callableGuard';
import { rawBodyFromRequest, runHttpProxyGate } from '../security/httpProxyGuard';
import {
    CacGatewayRequestLike,
    CacGatewayResponseLike,
    sendError,
} from './cacGatewayContract';
import {
    AssertionKeyring,
    CAC_ASSERTION_HEADER_NAME,
    mintTenantAssertion,
} from './tenantAssertion';

/**
 * ENC-1030: CAC gateway — an authenticated MCP passthrough to the CAC
 * daemon.
 *
 * The Enclave app POSTs its existing MCP JSON-RPC calls here with a
 * Firebase ID token as bearer. The gateway verifies the token
 * (revocation-checked), asserts entitlement, rate limits per user, and
 * resolves the tenant as the verified uid ONLY: tenant identity never
 * comes from the request. Identity-shaped fields smuggled in the body,
 * headers, or query are stripped/reported, never forwarded. The gateway
 * mints a short-lived signed tenant assertion for the verified uid and
 * forwards the JSON-RPC body to the CAC daemon with the daemon's
 * transport bearer plus the assertion header. Responses pass through
 * verbatim.
 */

// The gateway's service account and the CAC_ASSERTION_SECRET,
// CAC_ASSERTION_SECRET_PREVIOUS, and CAC_DAEMON_MCP_TOKEN secrets must be
// provisioned before deploy (P5).
export const CAC_GATEWAY_SERVICE_ACCOUNT =
    'enclave-cac-gateway@enclave-497101.iam.gserviceaccount.com';

const DEFAULT_UPSTREAM_TIMEOUT_MS = 870_000;

const cacAssertionSecret = defineSecret('CAC_ASSERTION_SECRET');
const cacAssertionSecretPrevious = defineSecret('CAC_ASSERTION_SECRET_PREVIOUS');
const cacDaemonMcpToken = defineSecret('CAC_DAEMON_MCP_TOKEN');
const cacDaemonMcpUrl = defineString('CAC_DAEMON_MCP_URL');
const cacAssertionKid = defineString('CAC_ASSERTION_KID', { default: 'k1' });
const cacAssertionKidPrevious = defineString('CAC_ASSERTION_KID_PREVIOUS', { default: 'k0' });

export interface CacDaemonClient {
    url: string;
    bearer: string;
    fetch: typeof fetch;
}

export interface CacGatewayCallEvent {
    uid: string;
    tenant: string;
    method: string | null;
    outcome: 'forwarded' | 'refused' | 'upstream_error';
    status?: number;
}

export interface CacGatewaySecurityEvent {
    uid?: string;
    kind: 'identity_field_in_request' | 'identity_header' | 'identity_query_param';
    fields: string[];
}

export interface CacGatewayDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    assertionKeyring: () => AssertionKeyring;
    newJti: () => string;
    daemon: CacDaemonClient;
    onCallLog: (event: CacGatewayCallEvent) => void;
    onSecurityEvent: (event: CacGatewaySecurityEvent) => void;
    nowMs: () => number;
    upstreamTimeoutMs?: number;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

// Identity-shaped keys (compared case-insensitively) that must never be
// taken from the request: the tenant is the verified uid, full stop.
const IDENTITY_KEYS: ReadonlySet<string> = new Set([
    'tenant',
    'tenant_id',
    'tenantid',
    'uid',
    'principal',
    'owner',
    'owner_id',
    'ownerid',
    'user_id',
    'userid',
]);

function isIdentityKey(key: string): boolean {
    return IDENTITY_KEYS.has(key.toLowerCase());
}

/**
 * Removes identity keys from one scope of the cloned body, recording the
 * dotted path of each removed field (names only, never values).
 */
function stripIdentityKeys(
    scope: Record<string, unknown>,
    prefix: string,
    fields: string[],
): void {
    for (const key of Object.keys(scope)) {
        if (isIdentityKey(key)) {
            delete scope[key];
            fields.push(prefix ? `${prefix}.${key}` : key);
        }
    }
}

interface SanitizedBody {
    body: Record<string, unknown>;
    identityFields: string[];
}

/**
 * Deep-clones the parsed JSON-RPC body and strips identity keys from the
 * three scopes a caller could smuggle them in: the top level, `params`,
 * and `params.arguments`.
 */
function sanitizeBody(parsed: Record<string, unknown>): SanitizedBody {
    const body = JSON.parse(JSON.stringify(parsed)) as Record<string, unknown>;
    const fields: string[] = [];
    stripIdentityKeys(body, '', fields);
    if (isRecord(body.params)) {
        stripIdentityKeys(body.params, 'params', fields);
        if (isRecord(body.params.arguments)) {
            stripIdentityKeys(body.params.arguments, 'params.arguments', fields);
        }
    }
    return { body, identityFields: fields };
}

function identityHeaderNames(headers: CacGatewayRequestLike['headers']): string[] {
    const fields: string[] = [];
    for (const name of Object.keys(headers)) {
        const lower = name.toLowerCase();
        if (lower.startsWith('x-tenant') || lower === 'x-uid' || lower === 'x-principal') {
            fields.push(name);
        }
    }
    return fields;
}

function identityQueryKeys(query: Record<string, unknown> | undefined): string[] {
    if (!query) {
        return [];
    }
    return Object.keys(query).filter((key) => isIdentityKey(key));
}

/**
 * Pure CAC gateway handler: method/body gates, the shared
 * verify → entitle → rate-limit gate, identity-field sanitization, then a
 * verbatim passthrough forward to the CAC daemon carrying a freshly
 * minted tenant assertion for the verified uid.
 */
export async function handleCacGatewayRequest(
    req: CacGatewayRequestLike,
    res: CacGatewayResponseLike,
    deps: CacGatewayDeps,
): Promise<void> {
    let clientDisconnected = false;
    let forwardInFlight = false;
    let forwardCompleted = false;
    const controller = new AbortController();

    const onDisconnect = (): void => {
        clientDisconnected = true;
        if (forwardInFlight && !forwardCompleted) {
            controller.abort();
        }
    };
    // Response close only, mirroring inferenceProxy: on Gen2/Express, req
    // "close" can fire as soon as the JSON body is consumed.
    res.on('close', onDisconnect);
    res.on('error', onDisconnect);

    try {
        if (req.method !== 'POST') {
            sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
            return;
        }

        let parsed: unknown;
        try {
            parsed = JSON.parse(rawBodyFromRequest(req).toString('utf8'));
        } catch {
            parsed = undefined;
        }
        if (!isRecord(parsed)) {
            deps.onCallLog({ uid: '', tenant: '', method: null, outcome: 'refused', status: 400 });
            sendError(res, 400, 'invalid_request', 'Invalid request.');
            return;
        }
        const method = typeof parsed.method === 'string' ? parsed.method : null;

        const gate = await runHttpProxyGate({
            authorization: req.headers.authorization,
            verifyIdToken: deps.verifyIdToken,
            assertEntitled: deps.assertEntitled,
            rateLimiter: {
                assertAndRecord: (uid, nowMs) =>
                    deps.rateLimiter.assertAndRecord(uid, CAC_GATEWAY_RATE_LIMIT, nowMs),
            },
            nowMs: deps.nowMs,
        });
        if (!gate.ok) {
            if (gate.code === 'unauthenticated') {
                deps.onCallLog({ uid: '', tenant: '', method, outcome: 'refused', status: 401 });
                sendError(res, 401, 'unauthenticated', 'User must be logged in to use CAC.');
            } else if (gate.code === 'permission-denied') {
                deps.onCallLog({ uid: '', tenant: '', method, outcome: 'refused', status: 403 });
                sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
            } else {
                deps.onCallLog({ uid: '', tenant: '', method, outcome: 'refused', status: 429 });
                sendError(
                    res,
                    429,
                    'rate_limited',
                    CAC_GATEWAY_RATE_LIMIT.errorMessage ??
                        'CAC gateway rate limit exceeded. Please try again later.',
                );
            }
            return;
        }
        const uid = gate.uid;
        const tenant = uid;

        // Sanitize + scan. Only field names/paths are ever reported; the
        // values of identity-shaped fields are never logged or forwarded.
        const { body: sanitizedBody, identityFields } = sanitizeBody(parsed);
        if (identityFields.length > 0) {
            deps.onSecurityEvent({ uid, kind: 'identity_field_in_request', fields: identityFields });
        }
        const headerFields = identityHeaderNames(req.headers);
        if (headerFields.length > 0) {
            deps.onSecurityEvent({ uid, kind: 'identity_header', fields: headerFields });
        }
        const queryFields = identityQueryKeys(req.query);
        if (queryFields.length > 0) {
            deps.onSecurityEvent({ uid, kind: 'identity_query_param', fields: queryFields });
        }

        const assertion = mintTenantAssertion({
            tenantUid: gate.uid,
            keyring: deps.assertionKeyring(),
            nowMs: deps.nowMs(),
            jti: deps.newJti(),
        });

        let upstream: Response;
        let upstreamBody: Buffer | undefined;
        forwardInFlight = true;
        const timeout = setTimeout(
            () => controller.abort(),
            deps.upstreamTimeoutMs ?? DEFAULT_UPSTREAM_TIMEOUT_MS,
        );
        try {
            upstream = await deps.daemon.fetch(deps.daemon.url, {
                method: 'POST',
                headers: {
                    Authorization: `Bearer ${deps.daemon.bearer}`,
                    'Content-Type': 'application/json',
                    [CAC_ASSERTION_HEADER_NAME]: assertion,
                },
                body: JSON.stringify(sanitizedBody),
                signal: controller.signal,
            });
            if (upstream.status !== 202) {
                upstreamBody = Buffer.from(await upstream.arrayBuffer());
            }
        } catch {
            if (clientDisconnected) {
                // Client is gone: end quietly, nothing to report upstream.
                return;
            }
            deps.onCallLog({ uid, tenant, method, outcome: 'upstream_error', status: 502 });
            sendError(res, 502, 'upstream_error', 'CAC daemon error.');
            return;
        } finally {
            clearTimeout(timeout);
            forwardInFlight = false;
        }

        if (upstream.status === 202) {
            // MCP notification accepted: no body passes through.
            res.writeHead(202, { 'cache-control': 'no-store' });
            res.end();
        } else {
            res.writeHead(upstream.status, {
                'content-type': upstream.headers.get('content-type') ?? 'application/json',
                'cache-control': 'no-store',
            });
            if (upstreamBody !== undefined && upstreamBody.length > 0) {
                res.write(upstreamBody);
            }
            res.end();
        }
        forwardCompleted = true;
        deps.onCallLog({ uid, tenant, method, outcome: 'forwarded', status: upstream.status });
    } catch {
        if (clientDisconnected || res.headersSent) {
            return;
        }
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

function defaultAssertionKeyring(): AssertionKeyring {
    const current = { kid: cacAssertionKid.value(), secret: cacAssertionSecret.value() };
    let previousSecret = '';
    try {
        previousSecret = cacAssertionSecretPrevious.value();
    } catch {
        // The previous secret is optional rotation overlap; an unset or
        // unreadable value simply means there is no previous key.
        previousSecret = '';
    }
    if (previousSecret) {
        return {
            current,
            previous: { kid: cacAssertionKidPrevious.value(), secret: previousSecret },
        };
    }
    return { current };
}

function defaultCacGatewayDeps(): CacGatewayDeps {
    return {
        // Revocation-checked (the `true` argument), a deliberate difference
        // from inferenceProxy: a revoked token must not reach the daemon.
        verifyIdToken: async (idToken) => {
            const decoded = await admin.auth().verifyIdToken(idToken, true);
            return { uid: decoded.uid };
        },
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) =>
                enforceCallableRateLimit(uid, policy, nowMs),
        },
        assertionKeyring: defaultAssertionKeyring,
        newJti: () => randomUUID(),
        daemon: {
            url: cacDaemonMcpUrl.value(),
            bearer: cacDaemonMcpToken.value(),
            fetch,
        },
        // Structured fields only: never the ID token or assertion values.
        onCallLog: (event) => {
            logger.info('cac gateway: call', { ...event });
        },
        onSecurityEvent: (event) => {
            logger.warn('cac gateway: identity field in request', { ...event });
        },
        nowMs: () => Date.now(),
    };
}

export const cacGateway = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        timeoutSeconds: 900,
        serviceAccount: CAC_GATEWAY_SERVICE_ACCOUNT,
        secrets: [cacAssertionSecret, cacAssertionSecretPrevious, cacDaemonMcpToken],
    },
    async (req, res) => {
        await handleCacGatewayRequest(
            req as unknown as CacGatewayRequestLike,
            res as unknown as CacGatewayResponseLike,
            defaultCacGatewayDeps(),
        );
    },
);
