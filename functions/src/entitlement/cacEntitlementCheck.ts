import { createHash, timingSafeEqual } from 'node:crypto';
import * as logger from 'firebase-functions/logger';
import { defineSecret } from 'firebase-functions/params';
import { onRequest } from 'firebase-functions/v2/https';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import { parseBearerToken } from '../security/httpProxyGuard';
import { EntitlementDocs, getEntitlementDocs, resolveEntitlementVerdict } from './assertEntitled';

export const cacEntitlementTokenSecret = defineSecret('CAC_ENTITLEMENT_TOKEN');

export const cacEntitlementCheckOptions = {
    region: 'us-central1',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
    secrets: [cacEntitlementTokenSecret],
    invoker: 'public',
};

export interface CacEntitlementCheckFailureLog {
    fn: 'cacEntitlementCheck';
    uid: string;
    code: string;
}

export interface CacEntitlementCheckDeps {
    getEntitlementDocs: (uid: string) => Promise<EntitlementDocs>;
    nowMs: () => number;
    logFailure: (entry: CacEntitlementCheckFailureLog) => void;
}

export interface CacEntitlementCheckRequest {
    method?: string;
    headers: Record<string, string | string[] | undefined>;
    body: unknown;
}

export type CacEntitlementCheckResult =
    | { status: 200; entitled: boolean }
    | { status: 400 | 401 | 404 | 405 | 500 };

function defaultCacEntitlementCheckDeps(): CacEntitlementCheckDeps {
    return {
        getEntitlementDocs,
        nowMs: () => Date.now(),
        logFailure: (entry) => logger.error('cacEntitlementCheck failed', entry),
    };
}

function errorCodeOf(error: unknown): string {
    if (typeof error === 'object' && error !== null && 'code' in error) {
        const raw = (error as { code?: unknown }).code;
        if (raw !== undefined && raw !== null && String(raw).length > 0) {
            return String(raw);
        }
    }
    return 'internal';
}

function bearerToken(headers: Record<string, string | string[] | undefined>): string | null {
    let raw: string | string[] | undefined;
    for (const [name, value] of Object.entries(headers)) {
        if (name.toLowerCase() === 'authorization') {
            raw = value;
            break;
        }
    }
    if (typeof raw !== 'string') {
        return null;
    }
    return parseBearerToken(raw);
}

function tokenMatches(provided: string, expected: string): boolean {
    if (provided.length === 0) {
        return false;
    }
    const providedDigest = createHash('sha256').update(provided, 'utf8').digest();
    const expectedDigest = createHash('sha256').update(expected, 'utf8').digest();
    return timingSafeEqual(providedDigest, expectedDigest);
}

export async function runCacEntitlementCheck(
    req: CacEntitlementCheckRequest,
    expectedToken: string,
    deps: CacEntitlementCheckDeps,
): Promise<CacEntitlementCheckResult> {
    const token = bearerToken(req.headers);
    if (token === null || !tokenMatches(token, expectedToken)) {
        return { status: 401 };
    }
    if (req.method !== 'POST') {
        return { status: 405 };
    }
    const body: unknown = req.body;
    if (typeof body !== 'object' || body === null || Array.isArray(body)) {
        return { status: 400 };
    }
    const uid = (body as { uid?: unknown }).uid;
    if (
        typeof uid !== 'string' ||
        uid.trim().length === 0 ||
        uid.includes('/') ||
        uid.includes('\\')
    ) {
        return { status: 400 };
    }
    try {
        const docs = await deps.getEntitlementDocs(uid);
        if (docs.stripe === undefined && docs.override === undefined) {
            return { status: 404 };
        }
        const verdict = resolveEntitlementVerdict(docs, deps.nowMs());
        return { status: 200, entitled: verdict.entitled };
    } catch (error) {
        deps.logFailure({ fn: 'cacEntitlementCheck', uid, code: errorCodeOf(error) });
        return { status: 500 };
    }
}

export const cacEntitlementCheck = onRequest(cacEntitlementCheckOptions, async (req, res) => {
    let expectedToken: string;
    try {
        expectedToken = cacEntitlementTokenSecret.value();
    } catch (error) {
        logger.error('cacEntitlementCheck failed', {
            fn: 'cacEntitlementCheck',
            code: errorCodeOf(error),
        });
        res.status(500).end();
        return;
    }
    const result = await runCacEntitlementCheck(
        { method: req.method, headers: req.headers, body: req.body },
        expectedToken,
        defaultCacEntitlementCheckDeps(),
    );
    if (result.status === 200) {
        res.status(200).json({ entitled: result.entitled });
    } else {
        res.status(result.status).end();
    }
});
