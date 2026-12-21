import { randomUUID } from 'node:crypto';
import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { defineSecret } from 'firebase-functions/params';
import { onRequest } from 'firebase-functions/v2/https';
import {
    assertUserEntitled,
    EntitlementDocs,
    getEntitlementDocs,
} from '../entitlement/assertEntitled';
import {
    enforceCallableRateLimit,
    INFERENCE_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    rawBodyFromRequest,
    runHttpProxyGate,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { LEDGER_API_SERVICE_ACCOUNT } from './usageLedgerApi';
import { UsageLedgerRepository } from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';
import { resolveUsagePeriod, USAGE_HOLD_TTL_MS } from './usageMeter';

/**
 * ENC-1156: Provided search/extract/X routes through the proxy.
 *
 * User-authed HTTPS endpoints mirroring the Android BYOK clients
 * (Tavily search/extract, Exa search/contents, X recent search) so a
 * Provided-model chat can use search tools without per-user BYOK
 * search credentials. Gate order mirrors `inferenceProxy` /
 * `providedUsage`: revocation-checked ID token (401) -> entitlement
 * (403 entitlement_required) -> shared proxy rate-limit bucket (429)
 * -> request validation (400) -> server-secret presence (503
 * search_not_configured) -> allowance reserve against the shared pool
 * (402 allowance_exhausted when the reserve fails, before upstream).
 * The upstream call runs only after a successful reserve; success
 * settles the fixed per-call Compute charge, upstream/network failure
 * releases the hold with no charge. Response bodies are the raw
 * upstream JSON so the Android clients keep their existing response
 * mapping byte-identical.
 *
 * Provider keys are Gen 2 secrets held server-side only; they are
 * never logged and never echoed (upstream error bodies are dropped).
 * The secret values are placeholders until they are created and
 * filled in GCP Secret Manager (Sean, 2026-12-22 direction).
 */
const tavilyApiKey = defineSecret('TAVILY_API_KEY');
const exaApiKey = defineSecret('EXA_API_KEY');
const xApiKey = defineSecret('X_API_KEY');

export const TAVILY_API_KEY_SECRET = tavilyApiKey;
export const EXA_API_KEY_SECRET = exaApiKey;
export const X_API_KEY_SECRET = xApiKey;

// Fixed per-call charges against the shared allowance pool, in
// micro-USD (1 USD = 1_000_000), kind `compute`. Placeholder values
// near current list pricing per call; retune when real provider
// pricing is confirmed. A $20 monthly allowance therefore covers
// roughly 4,000 web searches (2,000 X searches) before exhaustion.
export const TAVILY_SEARCH_COST_MICRO_USD = 5_000;
export const TAVILY_EXTRACT_COST_MICRO_USD = 5_000;
export const EXA_SEARCH_COST_MICRO_USD = 5_000;
export const EXA_CONTENTS_COST_MICRO_USD = 5_000;
export const X_SEARCH_COST_MICRO_USD = 10_000;

const MAX_QUERY_CHARS = 2000;
const MAX_URL_CHARS = 2000;
const MAX_EXTRACT_URLS = 20;
const MAX_NEXT_TOKEN_CHARS = 512;

const TAVILY_SEARCH_URL = 'https://api.tavily.com/search';
const TAVILY_EXTRACT_URL = 'https://api.tavily.com/extract';
const EXA_SEARCH_URL = 'https://api.exa.ai/search';
const EXA_CONTENTS_URL = 'https://api.exa.ai/contents';
const X_RECENT_SEARCH_URL = 'https://api.x.com/2/tweets/search/recent';
const X_TWEET_FIELDS = 'public_metrics,created_at,author_id,entities,referenced_tweets';
const X_EXPANSIONS =
    'author_id,attachments.media_keys,referenced_tweets.id,referenced_tweets.id.author_id';

type SecretKind = 'tavily' | 'exa' | 'x';

interface ValidatedSearchParams {
    query?: string;
    urls?: string[];
    extractDepth?: string;
    format?: string;
    sortOrder?: string;
    nextToken?: string | null;
}

interface UpstreamRequestSpec {
    url: string;
    init: RequestInit;
}

interface ProvidedSearchOperation {
    costMicroUsd: number;
    secretKind: SecretKind;
    secrets: [ReturnType<typeof defineSecret>];
    validate: (body: Record<string, unknown> | undefined) => ValidatedSearchParams | undefined;
    buildUpstream: (params: ValidatedSearchParams, secret: string) => UpstreamRequestSpec;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function parseRequestJson(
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

function validateQuery(
    body: Record<string, unknown> | undefined,
): string | undefined {
    const query = body?.query;
    if (
        typeof query !== 'string' ||
        query.trim().length === 0 ||
        query.length > MAX_QUERY_CHARS
    ) {
        return undefined;
    }
    return query;
}

function validateUrls(
    body: Record<string, unknown> | undefined,
): string[] | undefined {
    const urls = body?.urls;
    if (!Array.isArray(urls) || urls.length === 0 || urls.length > MAX_EXTRACT_URLS) {
        return undefined;
    }
    for (const url of urls) {
        if (typeof url !== 'string' || url.length === 0 || url.length > MAX_URL_CHARS) {
            return undefined;
        }
        let parsed: URL;
        try {
            parsed = new URL(url);
        } catch {
            return undefined;
        }
        if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
            return undefined;
        }
    }
    return urls as string[];
}

function sanitizeNextToken(value: unknown): string | null | undefined {
    if (value === undefined || value === null) {
        return null;
    }
    if (typeof value !== 'string' || value.length > MAX_NEXT_TOKEN_CHARS) {
        return undefined;
    }
    // Mirrors the Android client's sanitizePaginationToken.
    const sanitized = value.trim().replace(/^["']+|["']+$/g, '');
    if (sanitized.length === 0 || sanitized.toLowerCase() === 'null') {
        return null;
    }
    return sanitized;
}

function refineXQuery(query: string): string {
    let refined = query;
    for (const filter of ['-is:retweet', '-is:nullcast']) {
        if (!refined.toLowerCase().includes(filter)) {
            refined = `${refined} ${filter}`;
        }
    }
    return refined;
}

export const PROVIDED_SEARCH_OPERATIONS = {
    tavily_search: {
        costMicroUsd: TAVILY_SEARCH_COST_MICRO_USD,
        secretKind: 'tavily',
        secrets: [tavilyApiKey],
        validate: (body) => {
            const query = validateQuery(body);
            return query === undefined ? undefined : { query };
        },
        buildUpstream: (params, secret) => ({
            url: TAVILY_SEARCH_URL,
            init: {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ query: params.query, api_key: secret }),
            },
        }),
    },
    tavily_extract: {
        costMicroUsd: TAVILY_EXTRACT_COST_MICRO_USD,
        secretKind: 'tavily',
        secrets: [tavilyApiKey],
        validate: (body) => {
            const urls = validateUrls(body);
            if (urls === undefined) {
                return undefined;
            }
            const extractDepth = body?.extract_depth ?? 'basic';
            const format = body?.format ?? 'markdown';
            if (extractDepth !== 'basic' && extractDepth !== 'advanced') {
                return undefined;
            }
            if (format !== 'markdown' && format !== 'text') {
                return undefined;
            }
            return { urls, extractDepth, format };
        },
        buildUpstream: (params, secret) => ({
            url: TAVILY_EXTRACT_URL,
            init: {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    urls: params.urls,
                    api_key: secret,
                    extract_depth: params.extractDepth,
                    format: params.format,
                }),
            },
        }),
    },
    exa_search: {
        costMicroUsd: EXA_SEARCH_COST_MICRO_USD,
        secretKind: 'exa',
        secrets: [exaApiKey],
        validate: (body) => {
            const query = validateQuery(body);
            return query === undefined ? undefined : { query };
        },
        buildUpstream: (params, secret) => ({
            url: EXA_SEARCH_URL,
            init: {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json',
                    'x-api-key': secret,
                },
                body: JSON.stringify({
                    query: params.query,
                    type: 'auto',
                    num_results: 10,
                    contents: { highlights: true },
                }),
            },
        }),
    },
    exa_contents: {
        costMicroUsd: EXA_CONTENTS_COST_MICRO_USD,
        secretKind: 'exa',
        secrets: [exaApiKey],
        validate: (body) => {
            const urls = validateUrls(body);
            return urls === undefined ? undefined : { urls };
        },
        buildUpstream: (params, secret) => ({
            url: EXA_CONTENTS_URL,
            init: {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json',
                    'x-api-key': secret,
                },
                body: JSON.stringify({
                    urls: params.urls,
                    text: { verbosity: 'full' },
                }),
            },
        }),
    },
    x_search: {
        costMicroUsd: X_SEARCH_COST_MICRO_USD,
        secretKind: 'x',
        secrets: [xApiKey],
        validate: (body) => {
            const query = validateQuery(body);
            if (query === undefined) {
                return undefined;
            }
            const rawSortOrder = body?.sortOrder ?? body?.sort_order ?? 'relevancy';
            if (typeof rawSortOrder !== 'string') {
                return undefined;
            }
            const sortOrder = rawSortOrder.toLowerCase();
            if (sortOrder !== 'relevancy' && sortOrder !== 'recency') {
                return undefined;
            }
            const nextToken = sanitizeNextToken(body?.nextToken ?? body?.next_token);
            if (nextToken === undefined) {
                return undefined;
            }
            return { query, sortOrder, nextToken };
        },
        buildUpstream: (params, secret) => {
            const url = new URL(X_RECENT_SEARCH_URL);
            url.searchParams.set('query', refineXQuery(params.query ?? ''));
            url.searchParams.set('max_results', '100');
            url.searchParams.set('sort_order', params.sortOrder ?? 'relevancy');
            url.searchParams.set('tweet.fields', X_TWEET_FIELDS);
            url.searchParams.set('expansions', X_EXPANSIONS);
            url.searchParams.set('user.fields', 'name,username,verified,public_metrics');
            url.searchParams.set('media.fields', 'type,url,alt_text');
            if (params.nextToken) {
                url.searchParams.set('next_token', params.nextToken);
            }
            return {
                url: url.toString(),
                init: {
                    method: 'GET',
                    headers: { Authorization: `Bearer ${secret}` },
                },
            };
        },
    },
} satisfies Record<string, ProvidedSearchOperation>;

export type ProvidedSearchOperationId = keyof typeof PROVIDED_SEARCH_OPERATIONS;

export interface ProvidedSearchDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: {
        assertAndRecord(uid: string, nowMs: number): Promise<void>;
    };
    repo: Pick<UsageLedgerRepository, 'reserve' | 'settle' | 'release'>;
    getEntitlementDocs: (uid: string) => Promise<EntitlementDocs>;
    upstreamFetch: typeof fetch;
    secrets: Record<SecretKind, () => string | undefined>;
    nowMs: () => number;
    newReservationId: () => string;
}

type ProvidedSearchReserveResult =
    | { ok: true; reservationId: string; periodKey: string }
    | { ok: false };

export async function handleProvidedSearchRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ProvidedSearchDeps,
    operationId: ProvidedSearchOperationId,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    const operation: ProvidedSearchOperation = PROVIDED_SEARCH_OPERATIONS[operationId];

    let uid: string;
    try {
        const gate = await runHttpProxyGate({
            authorization: req.headers.authorization,
            verifyIdToken: deps.verifyIdToken,
            assertEntitled: deps.assertEntitled,
            rateLimiter: deps.rateLimiter,
            nowMs: deps.nowMs,
        });
        if (!gate.ok) {
            if (gate.code === 'unauthenticated') {
                sendError(res, 401, 'unauthenticated', 'User must be logged in to use search.');
            } else if (gate.code === 'permission-denied') {
                sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
            } else {
                sendError(
                    res,
                    429,
                    'rate_limited',
                    'Search rate limit exceeded. Please try again later.',
                );
            }
            return;
        }
        uid = gate.uid;
    } catch {
        logger.error('provided search: gate failed', { operation: operationId });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }

    const params = operation.validate(parseRequestJson(req));
    if (params === undefined) {
        sendError(res, 400, 'invalid_request', 'Invalid request.');
        return;
    }

    let secret: string | undefined;
    try {
        secret = deps.secrets[operation.secretKind]();
    } catch {
        secret = undefined;
    }
    if (secret === undefined || secret.trim().length === 0) {
        // Distinct server-configuration failure: never crash, never
        // charge, and never reach upstream without a provider key.
        logger.error('provided search: provider secret not configured', {
            operation: operationId,
        });
        sendError(res, 503, 'search_not_configured', 'Search is not configured.');
        return;
    }

    const nowMs = deps.nowMs();
    let reservation: ProvidedSearchReserveResult;
    try {
        const docs = await deps.getEntitlementDocs(uid);
        const period = resolveUsagePeriod(docs, nowMs);
        if (!period) {
            // Entitled but no finite allowance period: fail closed
            // like the proxy meter. Never serve unmetered.
            logger.warn('provided search: allowance unresolved', { uid });
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
        const reserveResult = await deps.repo.reserve({
            uid,
            period,
            kind: 'compute',
            model: operationId,
            estimatedMicroUsd: operation.costMicroUsd,
            nowMs,
            holdTtlMs: USAGE_HOLD_TTL_MS,
            reservationId: deps.newReservationId(),
        });
        reservation = reserveResult.ok
            ? {
                  ok: true,
                  reservationId: reserveResult.reservationId,
                  periodKey: reserveResult.periodKey,
              }
            : { ok: false };
    } catch {
        logger.error('provided search: usage reserve failed', { uid, operation: operationId });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    if (!reservation.ok) {
        sendError(res, 402, 'allowance_exhausted', 'Monthly allowance exhausted.');
        return;
    }
    const reservationId = reservation.reservationId;
    const periodKey = reservation.periodKey;

    const releaseHold = async (reason: string): Promise<void> => {
        try {
            await deps.repo.release({
                uid,
                periodKey,
                reservationId,
                nowMs: deps.nowMs(),
            });
        } catch {
            logger.warn('provided search: usage release failed', {
                uid,
                reservationId,
                reason,
            });
        }
    };

    const upstream = operation.buildUpstream(params, secret);
    let upstreamResponse: Response;
    try {
        upstreamResponse = await deps.upstreamFetch(upstream.url, upstream.init);
    } catch {
        await releaseHold('upstream_network_error');
        logger.warn('provided search: upstream fetch failed', { uid, operation: operationId });
        sendError(res, 502, 'upstream_error', 'Upstream provider error.');
        return;
    }

    if (upstreamResponse.status < 200 || upstreamResponse.status >= 300) {
        await releaseHold('upstream_error');
        // Status only: the upstream body is never echoed or logged.
        logger.warn('provided search: upstream error', {
            uid,
            operation: operationId,
            status: upstreamResponse.status,
        });
        sendError(res, 502, 'upstream_error', 'Upstream provider error.');
        return;
    }

    let upstreamBody: unknown;
    try {
        upstreamBody = JSON.parse(await upstreamResponse.text()) as unknown;
    } catch {
        await releaseHold('upstream_malformed');
        logger.warn('provided search: upstream malformed body', {
            uid,
            operation: operationId,
        });
        sendError(res, 502, 'upstream_error', 'Upstream provider error.');
        return;
    }

    try {
        await deps.repo.settle({
            uid,
            periodKey,
            reservationId,
            actualMicroUsd: operation.costMicroUsd,
            outcome: 'completed',
            nowMs: deps.nowMs(),
        });
    } catch {
        // The reaper converts the orphaned hold at its estimate (the
        // same fixed cost), so the client response must not fail
        // because settlement failed after a successful upstream call.
        logger.error('provided search: usage settle failed; reaper will convert hold', {
            uid,
            reservationId,
        });
    }
    res.status(200).json(upstreamBody);
}

function secretValue(secret: ReturnType<typeof defineSecret>): string | undefined {
    try {
        const value = secret.value();
        return value === undefined ? undefined : value;
    } catch {
        return undefined;
    }
}

function defaultProvidedSearchDeps(): ProvidedSearchDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: (uid) => assertUserEntitled(uid),
        rateLimiter: {
            assertAndRecord: (uid, nowMs) =>
                enforceCallableRateLimit(uid, INFERENCE_PROXY_RATE_LIMIT, nowMs),
        },
        repo: createFirestoreUsageLedgerRepository(admin.firestore()),
        getEntitlementDocs,
        upstreamFetch: fetch,
        secrets: {
            tavily: () => secretValue(tavilyApiKey),
            exa: () => secretValue(exaApiKey),
            x: () => secretValue(xApiKey),
        },
        nowMs: () => Date.now(),
        newReservationId: () => randomUUID(),
    };
}

// Same dedicated identity as providedUsage: this endpoint verifies
// revocation-checked ID tokens (roles/firebaseauth.viewer, already
// granted), reads entitlement docs + the usage ledger
// (roles/datastore.user), and reads its one provider secret. The
// secret-accessor grant lands when the secret is created.
function makeProvidedSearchFunction(operationId: ProvidedSearchOperationId) {
    const operation: ProvidedSearchOperation = PROVIDED_SEARCH_OPERATIONS[operationId];
    return onRequest(
        {
            region: 'us-central1',
            invoker: 'public',
            serviceAccount: LEDGER_API_SERVICE_ACCOUNT,
            secrets: operation.secrets,
        },
        async (req, res) => {
            await handleProvidedSearchRequest(
                req as unknown as HttpProxyRequestLike,
                res as unknown as HttpProxyResponseLike,
                defaultProvidedSearchDeps(),
                operationId,
            );
        },
    );
}

export const providedWebSearch = makeProvidedSearchFunction('tavily_search');
export const providedWebExtract = makeProvidedSearchFunction('tavily_extract');
export const providedExaSearch = makeProvidedSearchFunction('exa_search');
export const providedExaContents = makeProvidedSearchFunction('exa_contents');
export const providedXSearch = makeProvidedSearchFunction('x_search');
