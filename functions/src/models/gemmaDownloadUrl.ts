import { defineSecret } from 'firebase-functions/params';
import { CallableRequest, HttpsError, onCall } from 'firebase-functions/v2/https';
import * as https from 'https';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    GEMMA_DOWNLOAD_RATE_LIMIT,
    requireGuardedCallerV2,
} from '../security/callableGuard';

/** Hugging Face repository holding the entitlement-gated Gemma build. */
export const GEMMA_HF_REPO = 'litert-community/gemma-4-E4B-it-litert-lm';
/**
 * Immutable HF commit whose blobs match the catalog sha256/size pin for
 * gemma-4-E4B-it.litertlm (ENC-869; verified 2026-12-14). Keep in sync with
 * the HF_PROXY asset's `huggingFaceRevision` in model_config.json;
 * scripts/check-model-pin-drift.py reads this constant and fails (exit 1)
 * when it diverges from the catalog pin or is missing/unparseable.
 * The drift script is wired in .github/workflows/model-pin-drift.yml as
 * the `model-pin-drift` job, running on pull requests and pushes to main
 * when model_config.json, scripts/check-model-pin-drift.py,
 * scripts/tests/test_check_model_pin_drift.py, or this file
 * (functions/src/models/gemmaDownloadUrl.ts) changes.
 * Deploy functions after changing.
 */
export const GEMMA_HF_REVISION = '80a37bb066c198b9464c839124b8541c33d5463f';

/**
 * The only file this callable will resolve. The client sends just a file name;
 * repo and revision are pinned server-side so an entitled caller cannot use
 * the server-held Hugging Face token to mint signed URLs for arbitrary repos.
 */
export const GEMMA_DOWNLOAD_ALLOWED_FILES: ReadonlySet<string> = new Set([
    'gemma-4-E4B-it.litertlm',
]);

/** Fallback TTL used when HF's CDN redirect carries no parseable `Expires` param. */
export const GEMMA_DOWNLOAD_FALLBACK_TTL_MILLIS = 60 * 60 * 1000;

export interface ResolveGemmaDownloadUrlResult {
    url: string;
    expiresAtMillis: number;
}

export interface GemmaSignedUrlResolver {
    resolveSignedUrl(
        repo: string,
        revision: string,
        fileName: string,
        token: string,
    ): Promise<string>;
}

export interface ResolveGemmaDownloadUrlDeps {
    resolver: GemmaSignedUrlResolver;
    token: string;
    nowMs: number;
}

/**
 * Validates the requested file name against the server-side Gemma allowlist.
 * Returns the file name on success; throws invalid-argument otherwise.
 */
export function validateGemmaFileName(fileName: unknown): string {
    if (typeof fileName !== 'string' || fileName.length === 0) {
        throw new HttpsError(
            'invalid-argument',
            'fileName must be a non-empty string.',
        );
    }
    if (!GEMMA_DOWNLOAD_ALLOWED_FILES.has(fileName)) {
        throw new HttpsError(
            'invalid-argument',
            'fileName is not an allowed Gemma model file.',
        );
    }
    return fileName;
}

function requireHfTokenValue(raw: string): string {
    const token = raw.trim();
    if (token === '') {
        throw new HttpsError(
            'failed-precondition',
            'Model downloads are not configured.',
        );
    }
    return token;
}

/**
 * Reads the server-held Hugging Face token from the environment.
 * Fails closed: without a token no signed URL is produced.
 * Kept as a pure helper for tests; the Gen 2 wrapper reads the
 * `defineSecret('HF_TOKEN')` value at call time instead of `process.env`.
 */
export function readHfToken(env: NodeJS.ProcessEnv = process.env): string {
    return requireHfTokenValue(env.HF_TOKEN ?? '');
}

/**
 * Extracts the expiry stamped on HF's CDN signed URL: its `Expires` query
 * param is epoch seconds (observed TTL ~1h from mint). Falls back to
 * now + fallback TTL when the param is absent or unparseable.
 */
export function parseSignedUrlExpiryMillis(url: string, nowMs: number): number {
    try {
        const expires = new URL(url).searchParams.get('Expires');
        const seconds = expires === null ? NaN : Number(expires);
        if (Number.isFinite(seconds) && seconds > 0) {
            return Math.round(seconds * 1000);
        }
    } catch {
        // Unparseable URL: fall through to the fallback TTL.
    }
    return nowMs + GEMMA_DOWNLOAD_FALLBACK_TTL_MILLIS;
}

/**
 * Pure handler: resolves the allowlisted Gemma file through the seam and
 * stamps expiry from HF's signed-URL `Expires` param. The token is only
 * passed to the resolver; it never appears in the result.
 */
export async function handleResolveGemmaDownloadUrl(
    validatedFileName: string,
    deps: ResolveGemmaDownloadUrlDeps,
): Promise<ResolveGemmaDownloadUrlResult> {
    const url = await deps.resolver.resolveSignedUrl(
        GEMMA_HF_REPO,
        GEMMA_HF_REVISION,
        validatedFileName,
        deps.token,
    );
    return { url, expiresAtMillis: parseSignedUrlExpiryMillis(url, deps.nowMs) };
}

const REDIRECT_STATUSES: ReadonlySet<number> = new Set([301, 302, 307, 308]);

function isTrustedHfRedirectHost(hostname: string): boolean {
    const host = hostname.toLowerCase();
    return (
        host === 'huggingface.co' ||
        host.endsWith('.huggingface.co') ||
        host === 'hf.co' ||
        host.endsWith('.hf.co')
    );
}

/**
 * Production resolver: issues an authenticated HEAD against HF's resolve
 * endpoint with manual redirect handling, and returns HF's short-lived CDN
 * signed URL from the redirect Location. The multi-GB bytes then flow
 * directly from HF's CDN to the client (Range-resumable); the token and the
 * request never touch the response. Error messages carry no token, URL, or
 * upstream body.
 */
export class HttpsGemmaSignedUrlResolver implements GemmaSignedUrlResolver {
    resolveSignedUrl(
        repo: string,
        revision: string,
        fileName: string,
        token: string,
    ): Promise<string> {
        const path = '/' + repo + '/resolve/' + revision + '/' + encodeURIComponent(fileName);
        return new Promise<string>((resolve, reject) => {
            const fail = () =>
                reject(
                    new HttpsError(
                        'internal',
                        'Hugging Face download is not available.',
                    ),
                );
            const req = https.request(
                {
                    hostname: 'huggingface.co',
                    path,
                    method: 'HEAD',
                    headers: { Authorization: 'Bearer ' + token },
                },
                (res) => {
                    res.resume();
                    const status = res.statusCode ?? 0;
                    const location = res.headers.location;
                    if (
                        REDIRECT_STATUSES.has(status) &&
                        typeof location === 'string' &&
                        location !== ''
                    ) {
                        let parsed: URL;
                        try {
                            parsed = new URL(location);
                        } catch {
                            fail();
                            return;
                        }
                        if (
                            parsed.protocol !== 'https:' ||
                            !isTrustedHfRedirectHost(parsed.hostname)
                        ) {
                            fail();
                            return;
                        }
                        resolve(location);
                        return;
                    }
                    fail();
                },
            );
            req.on('error', fail);
            req.end();
        });
    }
}

type ResolverFactory = () => GemmaSignedUrlResolver;

let resolverFactory: ResolverFactory = () => new HttpsGemmaSignedUrlResolver();

/** Test seam: swap the resolver constructed by the callable wrapper. */
export function setGemmaSignedUrlResolverFactory(factory: ResolverFactory): void {
    resolverFactory = factory;
}

export function resetGemmaSignedUrlResolverFactory(): void {
    resolverFactory = () => new HttpsGemmaSignedUrlResolver();
}

export const hfToken = defineSecret('HF_TOKEN');

export const gemmaDownloadCallOptions = {
    region: 'us-central1',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
    secrets: [hfToken],
};

export interface ResolveGemmaDownloadUrlRequest {
    fileName?: unknown;
}

export interface ResolveGemmaDownloadUrlCallableDeps {
    resolver: GemmaSignedUrlResolver;
    token: string;
    nowMs: number;
    assertEntitled: (uid: string) => Promise<void>;
}

function defaultResolveGemmaDownloadUrlDeps(): ResolveGemmaDownloadUrlCallableDeps {
    return {
        resolver: resolverFactory(),
        token: hfToken.value(),
        nowMs: Date.now(),
        assertEntitled: assertUserEntitled,
    };
}

export async function runResolveGemmaDownloadUrl(
    req: CallableRequest<ResolveGemmaDownloadUrlRequest>,
    deps: ResolveGemmaDownloadUrlCallableDeps,
): Promise<ResolveGemmaDownloadUrlResult> {
    await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to download models.',
        beforeRateLimit: (uid) => deps.assertEntitled(uid),
        rateLimitPolicy: GEMMA_DOWNLOAD_RATE_LIMIT,
    });
    const fileName = validateGemmaFileName(req.data?.fileName);
    const token = requireHfTokenValue(deps.token);
    return handleResolveGemmaDownloadUrl(fileName, {
        resolver: deps.resolver,
        token,
        nowMs: deps.nowMs,
    });
}

export const resolveGemmaDownloadUrl = onCall<ResolveGemmaDownloadUrlRequest>(
    gemmaDownloadCallOptions,
    (req) => runResolveGemmaDownloadUrl(req, defaultResolveGemmaDownloadUrlDeps()),
);
