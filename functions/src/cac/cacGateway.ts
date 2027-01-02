import { randomUUID } from 'node:crypto';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { defineSecret, defineString } from 'firebase-functions/params';
import { assertUserEntitled, ENTITLEMENT_REQUIRED_MESSAGE } from '../entitlement/assertEntitled';
import {
    CAC_GATEWAY_RATE_LIMIT,
    CallableRateLimiter,
    enforceCallableRateLimit,
} from '../security/callableGuard';
import {
    HttpProxyGateOutcome,
    HttpProxyGateRejection,
    HttpProxyGateRejectionCode,
    UnauthenticatedReason,
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    rawBodyFromRequest,
    rejectGateRejection,
    runHttpProxyGate,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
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
 * verbatim. ENC-1102 management routes ride the same stack.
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

export type CacGatewayCallEvent = CacGatewayRefusedCallEvent | CacGatewayForwardedCallEvent | CacGatewayUpstreamErrorCallEvent;

// Null on pre-auth refusals, where no uid has been verified yet —
// never an empty-string sentinel.
// ENC-1327: the refused variant requires `reason` (the gate's
// unauthenticated reason, the gate code for entitlement/rate-limit
// refusals, or the structural refusal code); only it may carry
// `authErrorCode`. Forwarded/upstream_error variants omit both.
export interface CacGatewayRefusedCallEvent {
    uid: string | null;
    tenant: string | null;
    method: string | null;
    outcome: 'refused';
    status: number;
    reason: UnauthenticatedReason | HttpProxyGateRejectionCode | StructuralRefusalCode;
    // Firebase auth error code from a failed ID-token verification
    // (e.g. auth/id-token-expired); absent when none was supplied.
    authErrorCode?: string;
}

export interface CacGatewayForwardedCallEvent {
    uid: string | null;
    tenant: string | null;
    method: string | null;
    outcome: 'forwarded';
    status: number;
}

export interface CacGatewayUpstreamErrorCallEvent {
    uid: string | null;
    tenant: string | null;
    method: string | null;
    outcome: 'upstream_error';
    status: number;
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
// Exported so tests assert against the same list production enforces.
export const IDENTITY_KEYS: ReadonlySet<string> = new Set([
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

export function isIdentityKey(key: string): boolean {
    return IDENTITY_KEYS.has(key.toLowerCase());
}

/**
 * The header-side extension of isIdentityKey: identity can also arrive
 * as dedicated headers, so any `x-tenant*` header, `x-uid`, or
 * `x-principal` is identity-shaped. Such headers are reported and never
 * forwarded — the daemon request is built from an explicit allowlist
 * (see MCP_REQUEST_HEADERS), so there is nothing to strip.
 */
export function isIdentityHeaderName(name: string): boolean {
    const lower = name.toLowerCase();
    return lower.startsWith('x-tenant') || lower === 'x-uid' || lower === 'x-principal';
}

/**
 * Recursively removes identity keys from the cloned body — objects and
 * arrays, at any depth — recording the dotted path of each removed
 * field (names only, never values). No identity-shaped field in any
 * scope reaches the daemon or its tools.
 */
function stripIdentityKeysDeep(value: unknown, prefix: string, fields: string[]): void {
    if (Array.isArray(value)) {
        for (let index = 0; index < value.length; index += 1) {
            stripIdentityKeysDeep(value[index], prefix ? `${prefix}.${index}` : `${index}`, fields);
        }
        return;
    }
    if (!isRecord(value)) {
        return;
    }
    for (const key of Object.keys(value)) {
        const path = prefix ? `${prefix}.${key}` : key;
        if (isIdentityKey(key)) {
            delete value[key];
            fields.push(path);
        } else {
            stripIdentityKeysDeep(value[key], path, fields);
        }
    }
}

interface SanitizedBody {
    body: Record<string, unknown>;
    identityFields: string[];
}

/** Deep-clones the parsed JSON-RPC body and strips identity keys at any depth. */
function sanitizeBody(parsed: Record<string, unknown>): SanitizedBody {
    const body = JSON.parse(JSON.stringify(parsed)) as Record<string, unknown>;
    const identityFields: string[] = [];
    stripIdentityKeysDeep(body, '', identityFields);
    return { body, identityFields };
}

function identityHeaderNames(headers: HttpProxyRequestLike['headers']): string[] {
    return Object.keys(headers).filter((name) => isIdentityHeaderName(name));
}

function identityQueryKeys(query: Record<string, unknown> | undefined): string[] {
    if (!query) {
        return [];
    }
    return Object.keys(query).filter((key) => isIdentityKey(key));
}

/**
 * Scans the request for smuggled identity — body fields at any depth,
 * identity headers, identity query params — emitting one security event
 * per scope that carried any, and returns the sanitized body. Only
 * field names/paths are ever reported; values are never logged or
 * forwarded.
 */
function scanIdentity(
    req: HttpProxyRequestLike,
    parsed: Record<string, unknown>,
    uid: string,
    deps: CacGatewayDeps,
): SanitizedBody {
    const sanitized = sanitizeBody(parsed);
    if (sanitized.identityFields.length > 0) {
        deps.onSecurityEvent({
            uid,
            kind: 'identity_field_in_request',
            fields: sanitized.identityFields,
        });
    }
    const headerFields = identityHeaderNames(req.headers);
    if (headerFields.length > 0) {
        deps.onSecurityEvent({ uid, kind: 'identity_header', fields: headerFields });
    }
    const queryFields = identityQueryKeys(req.query);
    if (queryFields.length > 0) {
        deps.onSecurityEvent({ uid, kind: 'identity_query_param', fields: queryFields });
    }
    return sanitized;
}

// Refusal fields for logRefused: the gate adapter passes the
// guard's GateRejectionLogFields structurally (its gateCode is not
// read here); structural refusals pass their code as the reason
// through this same signature.
interface RefusedLogFields {
    status: number;
    reason: CacGatewayRefusedCallEvent['reason'];
    authErrorCode?: string;
}

function logRefused(deps: CacGatewayDeps, method: string | null, fields: RefusedLogFields): void {
    deps.onCallLog({
        uid: null,
        tenant: null,
        method,
        outcome: 'refused',
        status: fields.status,
        reason: fields.reason,
        ...(fields.authErrorCode ? { authErrorCode: fields.authErrorCode } : {}),
    });
}

const STRUCTURAL_REFUSALS = {
    not_found: { status: 404, message: 'Not found.' },
    method_not_allowed: { status: 405, message: 'Method not allowed.' },
    invalid_request: { status: 400, message: 'Invalid request.' },
} as const;

export type StructuralRefusalCode = keyof typeof STRUCTURAL_REFUSALS;

/** Logs a structural refusal and sends its error from the code's table entry. */
function refuseStructural(
    deps: CacGatewayDeps,
    res: HttpProxyResponseLike,
    method: string | null,
    code: StructuralRefusalCode,
): void {
    const { status, message } = STRUCTURAL_REFUSALS[code];
    logRefused(deps, method, { status, reason: code });
    sendError(res, status, code, message);
}

/** Maps a gate rejection to its call-log line and error response. */
function rejectGate(
    gate: HttpProxyGateRejection,
    method: string | null,
    deps: CacGatewayDeps,
    res: HttpProxyResponseLike,
): void {
    rejectGateRejection(
        res,
        gate,
        {
            unauthenticated: 'User must be logged in to use CAC.',
            'permission-denied': ENTITLEMENT_REQUIRED_MESSAGE,
            'resource-exhausted':
                CAC_GATEWAY_RATE_LIMIT.errorMessage ??
                'CAC gateway rate limit exceeded. Please try again later.',
        },
        {
            // gateCode is dropped at this boundary: RefusedLogFields
            // does not read it from the guard's logFields.
            log: (fields) => logRefused(deps, method, fields),
        },
    );
}

// MCP Streamable HTTP headers the gateway passes through, via an
// explicit allowlist: [lowercase name on the client request, canonical
// name sent to the daemon]. Everything else the client sent — identity
// headers included — is dropped; the client's Authorization is replaced
// by the daemon bearer plus the tenant assertion.
const MCP_REQUEST_HEADERS: ReadonlyArray<readonly [string, string]> = [
    ['accept', 'Accept'],
    ['mcp-session-id', 'Mcp-Session-Id'],
    ['mcp-protocol-version', 'MCP-Protocol-Version'],
    ['last-event-id', 'Last-Event-ID'],
];

function headerValue(
    headers: HttpProxyRequestLike['headers'],
    lowerName: string,
): string | undefined {
    for (const name of Object.keys(headers)) {
        if (name.toLowerCase() === lowerName) {
            const value = headers[name];
            const single = Array.isArray(value) ? value[0] : value;
            return single && single.length > 0 ? single : undefined;
        }
    }
    return undefined;
}

function baseDaemonHeaders(daemonBearer: string, assertion: string): Record<string, string> {
    return { Authorization: `Bearer ${daemonBearer}`, [CAC_ASSERTION_HEADER_NAME]: assertion };
}

function daemonRequestHeaders(
    reqHeaders: HttpProxyRequestLike['headers'],
    daemonBearer: string,
    assertion: string,
): Record<string, string> {
    const headers: Record<string, string> = { ...baseDaemonHeaders(daemonBearer, assertion), 'Content-Type': 'application/json' };
    for (const [lowerName, canonicalName] of MCP_REQUEST_HEADERS) {
        const value = headerValue(reqHeaders, lowerName);
        if (value !== undefined) {
            headers[canonicalName] = value;
        }
    }
    // A spec-compliant MCP daemon may 406 a request whose Accept offers
    // neither JSON nor SSE; default to offering both when the client
    // sent none.
    if (headers.Accept === undefined) {
        headers.Accept = 'application/json, text/event-stream';
    }
    return headers;
}

// ENC-1102: management routes through the same gate stack as MCP.
// Exact shapes only; `{seg}` is one non-empty, non-dot segment.
interface ManagementRoute {
    httpMethod: 'GET' | 'POST';
    pathTemplate: string;
    segments: ReadonlyArray<string>;
    binary: boolean;
}

function mgmtRoute(httpMethod: 'GET' | 'POST', pathTemplate: string, binary = false): ManagementRoute {
    return { httpMethod, pathTemplate, segments: pathTemplate.split('/').slice(1), binary };
}

const MANAGEMENT_ROUTES: ReadonlyArray<ManagementRoute> = [
    mgmtRoute('GET', '/api/environments'),
    mgmtRoute('POST', '/api/environments'),
    mgmtRoute('GET', '/api/environments/{seg}'),
    mgmtRoute('GET', '/api/environments/{seg}/branches'),
    mgmtRoute('POST', '/api/environments/{seg}/{seg}'),
    mgmtRoute('GET', '/api/checkpoints'),
    mgmtRoute('GET', '/api/account/github-installation'),
    mgmtRoute('POST', '/api/account/github/connect'),
    mgmtRoute('POST', '/api/account/github-installation/unregister'),
    mgmtRoute('GET', '/api/sessions/{seg}/pull-requests'),
    mgmtRoute('GET', '/api/sessions/{seg}/pull-requests/{seg}'),
    mgmtRoute('POST', '/api/sessions/{seg}/pull-requests/{seg}/merge'),
    mgmtRoute('GET', '/api/sessions/{seg}/working-diff'),
    mgmtRoute('GET', '/api/sessions/{seg}/artifacts'),
    mgmtRoute('GET', '/api/sessions/{seg}/artifacts/{seg}', true),
    mgmtRoute('POST', '/api/sessions/{seg}/artifacts/{seg}/ack'),
];

function isPathSegment(segment: string): boolean {
    if (segment.length === 0 || segment === '.' || segment === '..') return false;
    // Classification must equal the forwarded path: URL normalization collapses encoded dot/slash segments.
    try {
        const decoded = decodeURIComponent(segment);
        return decoded !== '.' && decoded !== '..' && !decoded.includes('/') && !decoded.includes('\\');
    } catch { return false; }
}

function routeShapeMatches(route: ManagementRoute, segments: string[]): boolean {
    if (route.segments.length !== segments.length) {
        return false;
    }
    return route.segments.every((expected, index) => {
        const actual = segments[index];
        return actual !== undefined && (expected === '{seg}' ? isPathSegment(actual) : expected === actual);
    });
}

type ManagementClassification =
    | { kind: 'route'; route: ManagementRoute }
    | { kind: 'method_not_allowed'; pathTemplate: string }
    | { kind: 'not_found' };

function classifyManagement(pathname: string, httpMethod: string): ManagementClassification {
    const segments = pathname.split('/').slice(1);
    const shapeMatches = MANAGEMENT_ROUTES.filter((route) => routeShapeMatches(route, segments));
    const first = shapeMatches[0];
    if (!first) return { kind: 'not_found' };
    const route = shapeMatches.find((candidate) => candidate.httpMethod === httpMethod);
    if (route) return { kind: 'route', route };
    return { kind: 'method_not_allowed', pathTemplate: first.pathTemplate };
}

function stripQueryAndFragment(value: string): string {
    const index = value.search(/[?#]/);
    return index >= 0 ? value.slice(0, index) : value;
}

// Pathname as sent, parsed by hand: URL parsing would normalize dot
// segments away before the route shapes could refuse them.
function requestPathname(req: HttpProxyRequestLike): string | undefined {
    const candidate = req as unknown as { path?: unknown; url?: unknown };
    if (typeof candidate.path === 'string' && candidate.path.length > 0) {
        return stripQueryAndFragment(candidate.path);
    }
    if (typeof candidate.url === 'string' && candidate.url.length > 0) {
        let rest = candidate.url;
        const schemeEnd = rest.indexOf('://');
        if (schemeEnd >= 0) {
            const afterScheme = rest.slice(schemeEnd + 3);
            const slash = afterScheme.indexOf('/');
            rest = slash >= 0 ? afterScheme.slice(slash) : '/';
        }
        return stripQueryAndFragment(rest);
    }
    return undefined;
}

function decodedQueryKey(rawKey: string): string {
    try { return decodeURIComponent(rawKey.replace(/\+/g, ' ')); } catch { return rawKey; }
}

// Query to forward: raw pairs as sent, or the parsed query object —
// either way minus identity keys (already reported by scanIdentity).
function managementQueryString(req: HttpProxyRequestLike): string {
    const candidate = req as unknown as { url?: unknown };
    if (typeof candidate.url === 'string') {
        const queryStart = candidate.url.indexOf('?');
        if (queryStart >= 0) {
            let raw = candidate.url.slice(queryStart + 1);
            const fragmentStart = raw.indexOf('#');
            if (fragmentStart >= 0) raw = raw.slice(0, fragmentStart);
            if (raw.length > 0) {
                return raw
                    .split('&')
                    .filter((pair) => !isIdentityKey(decodedQueryKey(pair.split('=')[0] ?? '').split('[')[0] ?? ''))
                    .join('&');
            }
        }
    }
    if (!req.query) return '';
    const params = new URLSearchParams();
    for (const [key, value] of Object.entries(req.query)) {
        if (isIdentityKey(key)) continue;
        const items = Array.isArray(value) ? value : [value];
        for (const item of items) {
            if (typeof item === 'string' || typeof item === 'number' || typeof item === 'boolean') params.append(key, String(item));
        }
    }
    return params.toString();
}

function managementDaemonRequestHeaders(
    daemonBearer: string,
    assertion: string,
    isPost: boolean,
    accept: string | null = 'application/json',
): Record<string, string> {
    const headers: Record<string, string> = { ...baseDaemonHeaders(daemonBearer, assertion) };
    if (accept !== null) headers.Accept = accept;
    if (isPost) headers['Content-Type'] = 'application/json';
    return headers;
}

async function runGatewayGate(
    req: HttpProxyRequestLike,
    deps: CacGatewayDeps,
): Promise<HttpProxyGateOutcome> {
    return runHttpProxyGate({
        authorization: req.headers.authorization,
        verifyIdToken: deps.verifyIdToken,
        assertEntitled: deps.assertEntitled,
        rateLimiter: {
            assertAndRecord: (uid, nowMs) =>
                deps.rateLimiter.assertAndRecord(uid, CAC_GATEWAY_RATE_LIMIT, nowMs),
        },
        nowMs: deps.nowMs,
    });
}

function mintAssertionFor(deps: CacGatewayDeps, uid: string): string {
    const keyring = deps.assertionKeyring();
    return mintTenantAssertion({ tenantUid: uid, keyring, nowMs: deps.nowMs(), jti: deps.newJti() });
}

function daemonResponseHeaders(
    upstream: Response,
    passthrough: ReadonlyArray<string> = [],
): Record<string, string> {
    const headers: Record<string, string> = {
        'content-type': upstream.headers.get('content-type') ?? 'application/json',
        'cache-control': 'no-store',
    };
    for (const name of passthrough) {
        const value = upstream.headers.get(name);
        if (value !== null) headers[name] = value;
    }
    // The session id the daemon assigned at initialize must reach the
    // client, or sessionful daemons reject every subsequent call.
    const sessionId = upstream.headers.get('mcp-session-id');
    if (sessionId) {
        headers['mcp-session-id'] = sessionId;
    }
    return headers;
}

/**
 * Streams the upstream body to the client chunk by chunk, respecting
 * write() backpressure/drain and stopping when the client disconnects.
 * Returns false when the stream broke (read error, abort, disconnect)
 * before the body completed. Mirrors streamUpstreamResponse in
 * inferenceProxy, minus the usage extraction.
 */
async function streamUpstreamBody(
    upstream: Response,
    res: HttpProxyResponseLike,
    isDisconnected: () => boolean,
): Promise<boolean> {
    if (!upstream.body) {
        return true;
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
    const waitForDrain = (): Promise<void> =>
        new Promise<void>((resolve) => {
            drainResolve = resolve;
        });
    try {
        for (;;) {
            const { done, value } = await reader.read();
            if (done) {
                return true;
            }
            if (value && value.byteLength > 0 && !isDisconnected()) {
                if (!res.write(value)) {
                    await waitForDrain();
                }
            }
            if (isDisconnected()) {
                return false;
            }
        }
    } catch {
        return false;
    }
}

interface ForwardState {
    inFlight: boolean;
    completed: boolean;
}

interface ForwardRequest {
    req: HttpProxyRequestLike;
    res: HttpProxyResponseLike;
    deps: CacGatewayDeps;
    uid: string;
    method: string | null;
    body: Record<string, unknown> | undefined;
    url: string;
    httpMethod: string;
    headers: Record<string, string>;
    swallow202: boolean;
    passthroughHeaders?: ReadonlyArray<string>;
    controller: AbortController;
    state: ForwardState;
    isDisconnected: () => boolean;
}

/**
 * Owns the daemon forward: the upstream timeout, the disconnect abort
 * (wired by the handler through `state`/`controller`), the response
 * passthrough (202 shape, streamed body, MCP session header), and the
 * call-log lines for every forward outcome.
 */
async function forwardToDaemon(forward: ForwardRequest): Promise<void> {
    const { deps, res, uid, method } = forward;
    let upstream: Response;
    forward.state.inFlight = true;
    const timeout = setTimeout(
        () => forward.controller.abort(),
        deps.upstreamTimeoutMs ?? DEFAULT_UPSTREAM_TIMEOUT_MS,
    );
    try {
        upstream = await deps.daemon.fetch(forward.url, {
            method: forward.httpMethod,
            headers: forward.headers,
            body: forward.body === undefined ? undefined : JSON.stringify(forward.body),
            signal: forward.controller.signal,
        });
    } catch {
        clearTimeout(timeout);
        forward.state.inFlight = false;
        if (forward.isDisconnected()) {
            // Client is gone: end quietly, nothing to report upstream.
            return;
        }
        deps.onCallLog({ uid, tenant: uid, method, outcome: 'upstream_error', status: 502 });
        sendError(res, 502, 'upstream_error', 'CAC daemon error.');
        return;
    }

    try {
        if (forward.swallow202 && upstream.status === 202) {
            // MCP notification accepted: no body passes through. Cancel
            // the upstream body so its connection is released at once
            // instead of lingering unconsumed until GC.
            await upstream.body?.cancel().catch(() => undefined);
            res.writeHead(202, { 'cache-control': 'no-store' });
            res.end();
            forward.state.completed = true;
            deps.onCallLog({ uid, tenant: uid, method, outcome: 'forwarded', status: 202 });
            return;
        }

        // Headers go out as soon as the daemon answers; the body then
        // streams, so SSE responses reach the client as events happen
        // instead of after the stream closes.
        res.writeHead(upstream.status, daemonResponseHeaders(upstream, forward.passthroughHeaders));
        const streamed = await streamUpstreamBody(upstream, res, forward.isDisconnected);
        res.end();
        forward.state.completed = true;
        if (forward.isDisconnected()) {
            return;
        }
        deps.onCallLog({
            uid,
            tenant: uid,
            method,
            outcome: streamed ? 'forwarded' : 'upstream_error',
            status: upstream.status,
        });
    } finally {
        clearTimeout(timeout);
        forward.state.inFlight = false;
    }
}

interface ManagementRequest {
    req: HttpProxyRequestLike; res: HttpProxyResponseLike; deps: CacGatewayDeps;
    pathname: string; httpMethod: string;
    controller: AbortController; state: ForwardState; isDisconnected: () => boolean;
}

// Empty/absent POST bodies forward as {} (the client sends bodyless posts).
async function handleManagementRequest(request: ManagementRequest): Promise<void> {
    const { req, res, deps, pathname, httpMethod } = request;
    const classification = classifyManagement(pathname, httpMethod);
    if (classification.kind === 'not_found') {
        refuseStructural(deps, res, null, 'not_found');
        return;
    }
    if (classification.kind === 'method_not_allowed') {
        refuseStructural(deps, res, `${httpMethod} ${classification.pathTemplate}`, 'method_not_allowed');
        return;
    }
    const route = classification.route;
    const template = `${route.httpMethod} ${route.pathTemplate}`;

    let parsed: Record<string, unknown> = {};
    if (route.httpMethod === 'POST') {
        const text = rawBodyFromRequest(req).toString('utf8').trim();
        if (text.length > 0) {
            let body: unknown;
            try {
                body = JSON.parse(text);
            } catch {
                body = undefined;
            }
            if (!isRecord(body)) {
                refuseStructural(deps, res, template, 'invalid_request');
                return;
            }
            parsed = body;
        }
    }

    const gate = await runGatewayGate(req, deps);
    if (!gate.ok) { rejectGate(gate, template, deps, res); return; }
    const uid = gate.uid;
    if (request.isDisconnected()) return;
    const { body } = scanIdentity(req, parsed, uid, deps);
    if (request.isDisconnected()) return;
    const assertion = mintAssertionFor(deps, uid);
    const isPost = route.httpMethod === 'POST';
    const query = managementQueryString(req);
    let origin: string;
    try { origin = new URL(deps.daemon.url).origin; } catch {
        deps.onCallLog({ uid, tenant: uid, method: template, outcome: 'upstream_error', status: 502 });
        sendError(res, 502, 'upstream_error', 'CAC daemon error.');
        return;
    }
    // Artifact downloads are raw binary (ENC-1091): no forced JSON Accept,
    // and the daemon's disposition/length/nosniff headers pass through.
    const isArtifactDownload = route.binary;
    await forwardToDaemon({
        req,
        res,
        deps,
        uid,
        method: template,
        body: isPost ? body : undefined,
        url: `${origin}${pathname}${query ? `?${query}` : ''}`,
        httpMethod: route.httpMethod,
        headers: managementDaemonRequestHeaders(
            deps.daemon.bearer,
            assertion,
            isPost,
            isArtifactDownload ? null : 'application/json',
        ),
        swallow202: false,
        passthroughHeaders: isArtifactDownload
            ? ['content-disposition', 'content-length', 'x-content-type-options']
            : undefined,
        controller: request.controller,
        state: request.state,
        isDisconnected: request.isDisconnected,
    });
}

/**
 * Pure CAC gateway handler, in sequence: method/body gates → the shared
 * verify → entitle → rate-limit gate → identity scan → mint → forward.
 * The steps live in rejectGate / scanIdentity / forwardToDaemon; this
 * function only wires the disconnect state machine and orchestrates.
 */
export async function handleCacGatewayRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: CacGatewayDeps,
): Promise<void> {
    let clientDisconnected = false;
    const controller = new AbortController();
    const forwardState: ForwardState = { inFlight: false, completed: false };

    const onDisconnect = (): void => {
        clientDisconnected = true;
        if (forwardState.inFlight && !forwardState.completed) {
            controller.abort();
        }
    };
    // Response close only, mirroring inferenceProxy: on Gen2/Express, req
    // "close" can fire as soon as the JSON body is consumed.
    res.on('close', onDisconnect);
    res.on('error', onDisconnect);

    try {
        const pathname = requestPathname(req);
        const httpMethod = req.method ?? '';
        if (pathname !== undefined && pathname !== '' && pathname !== '/') {
            await handleManagementRequest({
                req, res, deps, pathname, httpMethod,
                controller, state: forwardState, isDisconnected: () => clientDisconnected,
            });
            return;
        }
        if (pathname === '/' && httpMethod !== 'POST') {
            refuseStructural(deps, res, null, 'not_found');
            return;
        }

        if (req.method !== 'POST') {
            refuseStructural(deps, res, null, 'method_not_allowed');
            return;
        }

        let parsed: unknown;
        try {
            parsed = JSON.parse(rawBodyFromRequest(req).toString('utf8'));
        } catch {
            parsed = undefined;
        }
        if (!isRecord(parsed)) {
            refuseStructural(deps, res, null, 'invalid_request');
            return;
        }
        const method = typeof parsed.method === 'string' ? parsed.method : null;

        const gate = await runGatewayGate(req, deps);
        if (!gate.ok) {
            rejectGate(gate, method, deps, res);
            return;
        }
        const uid = gate.uid;

        // A client that disconnected during the gate gets no forward:
        // minting would burn an assertion jti at the daemon and the
        // daemon call would serve a dead socket.
        if (clientDisconnected) {
            return;
        }

        const { body } = scanIdentity(req, parsed, uid, deps);

        if (clientDisconnected) {
            return;
        }

        const assertion = mintAssertionFor(deps, uid);

        await forwardToDaemon({
            req,
            res,
            deps,
            uid,
            method,
            body,
            url: deps.daemon.url,
            httpMethod: 'POST',
            headers: daemonRequestHeaders(req.headers, deps.daemon.bearer, assertion),
            swallow202: true,
            controller,
            state: forwardState,
            isDisconnected: () => clientDisconnected,
        });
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
        verifyIdToken: verifyIdTokenRevocationChecked,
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
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultCacGatewayDeps(),
        );
    },
);
