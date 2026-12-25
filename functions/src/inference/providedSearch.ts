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
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { KmsEnvelopeClient } from './byokKms';
import {
    BYOK_SEARCH_PROVIDER_MATRIX,
    ByokSearchProviderId,
    byokSearchAuthHeader,
} from './byokProviderMatrix';
import { getDefaultByokKms, getDefaultByokStore } from './byokShared';
import { ByokVaultStore } from './byokVaultStore';
import { LEDGER_API_SERVICE_ACCOUNT } from './usageLedgerApi';
import { UsageLedgerRepository } from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';
import {
    handleProvidedRequest,
    ProvidedUpstreamOutcome,
    secretValue,
} from './providedPipeline';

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
 * ENC-1162 BYOK branch: a string `credentialId` in the body selects
 * it (discriminated exactly like the chat BYOK proxy). The caller's
 * vaulted credential for this handler's provider is decrypted
 * in-process and the request is forwarded with the vault key in the
 * provider's auth header; the upstream status and body pass through
 * and NOTHING is reserved or settled (the spend is the user's own
 * provider quota). Absent `credentialId` runs the Provided flow
 * below byte-for-byte, metering included. The shared 401/403/429
 * gate runs before either branch.
 *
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
    /** ENC-1162: vault provider this handler's BYOK branch accepts. */
    byokProviderId: ByokSearchProviderId;
    /** Canonical provider path (matrix-relative) for the BYOK branch. */
    byokPath: string;
    secrets: [ReturnType<typeof defineSecret>];
    validate: (body: Record<string, unknown> | undefined) => ValidatedSearchParams | undefined;
    buildUpstream: (params: ValidatedSearchParams, secret: string) => UpstreamRequestSpec;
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
        byokProviderId: 'tavily',
        byokPath: '/search',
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
        byokProviderId: 'tavily',
        byokPath: '/extract',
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
        byokProviderId: 'exa',
        byokPath: '/search',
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
        byokProviderId: 'exa',
        byokPath: '/contents',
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
        byokProviderId: 'xai-x',
        byokPath: '/2/tweets/search/recent',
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
    /**
     * ENC-1162 vault access for the BYOK branch. Optional so Provided-only
     * deployments/tests need no vault wiring; a BYOK-branch request
     * without them is a 500 (server misconfiguration), never a fallthrough
     * to the metered Provided flow.
     */
    byokStore?: ByokVaultStore;
    byokKms?: KmsEnvelopeClient;
}

export async function handleProvidedSearchRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ProvidedSearchDeps,
    operationId: ProvidedSearchOperationId,
): Promise<void> {
    const operation: ProvidedSearchOperation = PROVIDED_SEARCH_OPERATIONS[operationId];
    await handleProvidedRequest(req, res, deps, {
        label: 'provided search',
        operationId,
        unauthenticatedMessage: 'User must be logged in to use search.',
        rateLimitedMessage: 'Search rate limit exceeded. Please try again later.',
        notConfiguredCode: 'search_not_configured',
        notConfiguredMessage: 'Search is not configured.',
        getSecret: (d) => d.secrets[operation.secretKind](),
        validateProvided: async (body) => operation.validate(body),
        validateByok: async (body) => operation.validate(body),
        chargeMicroUsd: () => operation.costMicroUsd,
        byokProviderIdFor: () => operation.byokProviderId,
        runProvided: (d, uid, validated, secret) =>
            runProvidedSearchOperation(d, uid, operationId, operation, validated, secret),
        runByok: (d, res2, uid, validated, body, apiKey) =>
            runByokSearchUpstream(d, res2, uid, operationId, operation, validated, body, apiKey),
    });
}

async function runProvidedSearchOperation(
    deps: ProvidedSearchDeps,
    uid: string,
    operationId: ProvidedSearchOperationId,
    operation: ProvidedSearchOperation,
    params: ValidatedSearchParams,
    secret: string,
): Promise<ProvidedUpstreamOutcome> {
    const upstream = operation.buildUpstream(params, secret);
    let upstreamResponse: Response;
    try {
        upstreamResponse = await deps.upstreamFetch(upstream.url, upstream.init);
    } catch {
        logger.warn('provided search: upstream fetch failed', { uid, operation: operationId });
        return { kind: 'failure', releaseReason: 'upstream_network_error' };
    }
    if (upstreamResponse.status < 200 || upstreamResponse.status >= 300) {
        // Status only: the upstream body is never echoed or logged.
        logger.warn('provided search: upstream error', {
            uid,
            operation: operationId,
            status: upstreamResponse.status,
        });
        return { kind: 'failure', releaseReason: 'upstream_error' };
    }
    let upstreamBody: unknown;
    try {
        upstreamBody = JSON.parse(await upstreamResponse.text()) as unknown;
    } catch {
        logger.warn('provided search: upstream malformed body', {
            uid,
            operation: operationId,
        });
        return { kind: 'failure', releaseReason: 'upstream_malformed' };
    }
    return { kind: 'success', body: upstreamBody };
}

/**
 * ENC-1162 BYOK branch upstream: forward to the canonical provider
 * endpoint with the vault key (the pipeline has already validated
 * the params and decrypted the credential). POST bodies forward
 * byte-identical apart from the stripped `credentialId` envelope
 * field; the X search builds the same recent-search URL the
 * Provided branch builds. Upstream status and body pass through
 * untouched. No ledger reserve/settle happens on this branch.
 */
async function runByokSearchUpstream(
    deps: ProvidedSearchDeps,
    res: HttpProxyResponseLike,
    uid: string,
    operationId: ProvidedSearchOperationId,
    operation: ProvidedSearchOperation,
    params: ValidatedSearchParams,
    body: Record<string, unknown>,
    apiKey: string,
): Promise<void> {
    const spec = BYOK_SEARCH_PROVIDER_MATRIX[operation.byokProviderId];
    let upstreamUrl: string;
    let upstreamInit: RequestInit;
    if (operationId === 'x_search') {
        // GET with discovery filters in the query string: reuse the
        // Provided builder so both branches construct the identical URL.
        const built = operation.buildUpstream(params, apiKey);
        upstreamUrl = built.url;
        upstreamInit = built.init;
    } else {
        const { credentialId: _envelope, ...forwardBody } = body;
        upstreamUrl = `${spec.baseUrl}${operation.byokPath}`;
        upstreamInit = {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
                ...byokSearchAuthHeader(operation.byokProviderId, apiKey),
            },
            body: JSON.stringify(forwardBody),
        };
    }

    let upstreamResponse: Response;
    try {
        upstreamResponse = await deps.upstreamFetch(upstreamUrl, upstreamInit);
    } catch {
        logger.warn('provided search BYOK: upstream fetch failed', {
            uid,
            operation: operationId,
        });
        sendError(res, 502, 'upstream_error', 'Upstream provider error.');
        return;
    }

    const upstreamBody = await upstreamResponse.text();
    const headers: Record<string, string> = {
        'Content-Type':
            upstreamResponse.headers.get('content-type') ?? 'application/json',
    };
    res.writeHead(upstreamResponse.status, headers);
    res.write(upstreamBody);
    res.end();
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
        byokStore: getDefaultByokStore(),
        // Lazy delegate: constructing the real KMS client needs
        // GCLOUD_PROJECT, which the Provided-only path must not require.
        byokKms: {
            wrapDek: (dek) => getDefaultByokKms().wrapDek(dek),
            unwrapDek: (wrapped) => getDefaultByokKms().unwrapDek(wrapped),
        },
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
