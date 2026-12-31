import * as admin from 'firebase-admin';
import { onRequest } from 'firebase-functions/v2/https';
import { randomBytes } from 'node:crypto';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import { KmsEnvelopeClient } from './inference/byokKms';
import { createFirestoreUserDekStore, UserDekStore } from './content/userDekStore';
import { getDefaultUserContentKms } from './content/userContentKms';
import {
    createFirestoreSharedChatDocumentLookup,
    isValidShareId,
} from './sharedChatUpload';
import {
    buildShareSecurityHeaders,
    extractShareIdFromRequest,
    handleShareHttpRequest,
    renderShareNotFoundPage,
    renderSharePageHtml,
    ShareDocumentLookup,
    ShareHttpRequest,
    ShareHttpResponse,
    DEEP_LINK_SCHEME,
} from './sharePage';
import {
    createShareSnapshotStorage,
    decryptShareSnapshotMedia,
    decryptShareSnapshotPayload,
    isShareSnapshotDoc,
    loadShareSnapshotJson,
    ShareSnapshotStorage,
} from './shareSnapshot';

export const shareOptions = {
    region: 'us-central1',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
    invoker: 'public',
};

export interface ShareFunctionDeps {
    lookup: ShareDocumentLookup;
    resolveBucketName: () => string;
    // ENC-1378 v2 snapshot read path; optional so legacy-only setups omit them.
    dekStore?: UserDekStore;
    kms?: KmsEnvelopeClient;
    storage?: ShareSnapshotStorage;
    nowMs?: () => number;
}

export interface ShareHttpRequestLike extends ShareHttpRequest {
    method?: string;
}

type SnapshotReadDeps = Pick<ShareFunctionDeps, 'dekStore' | 'kms' | 'storage' | 'nowMs'> & {
    dekStore: UserDekStore;
    kms: KmsEnvelopeClient;
    storage: ShareSnapshotStorage;
    nowMs: () => number;
};

function readDeps(deps: ShareFunctionDeps): SnapshotReadDeps | null {
    if (!deps.dekStore || !deps.kms || !deps.storage) return null;
    return {
        dekStore: deps.dekStore,
        kms: deps.kms,
        storage: deps.storage,
        nowMs: deps.nowMs ?? (() => Date.now()),
    };
}

function defaultShareFunctionDeps(): ShareFunctionDeps {
    const firestore = admin.firestore();
    const sharedChatLookup = createFirestoreSharedChatDocumentLookup(firestore);
    return {
        lookup: {
            getById: async (shareId) => {
                const doc = await sharedChatLookup.getById(shareId);
                return doc ? { ...doc } : null;
            },
        },
        resolveBucketName: () => admin.storage().bucket().name,
        dekStore: createFirestoreUserDekStore(firestore),
        kms: getDefaultUserContentKms(),
        storage: createShareSnapshotStorage(admin.storage().bucket()),
        nowMs: () => Date.now(),
    };
}

function jsonNotFound(): ShareHttpResponse {
    return {
        status: 404,
        headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' },
        body: JSON.stringify({ error: 'not_found' }),
    };
}

function plainNotFound(): ShareHttpResponse {
    return {
        status: 404,
        headers: {
            'Content-Type': 'text/plain; charset=utf-8',
            'Cache-Control': 'no-store',
            'X-Content-Type-Options': 'nosniff',
        },
        body: 'Not Found',
    };
}

function wantsJson(req: ShareHttpRequestLike): boolean {
    if (req.query?.format === 'json') return true;
    if (!req.url) return false;
    const queryStart = req.url.indexOf('?');
    if (queryStart < 0) return false;
    return new URLSearchParams(req.url.slice(queryStart + 1)).get('format') === 'json';
}

function mediaRouteId(req: ShareHttpRequestLike): string | null {
    const rawPath = (req.path ?? req.url ?? '').split('?')[0];
    const match = rawPath.match(/\/share\/[^/]+\/media\/([^/]+)\/?$/);
    return match ? match[1].split('?')[0] : null;
}

export async function runShareHttpRequest(
    req: ShareHttpRequestLike,
    deps: ShareFunctionDeps,
): Promise<ShareHttpResponse> {
    if (req.method !== 'GET' && req.method !== 'HEAD') {
        return {
            status: 405,
            headers: { Allow: 'GET, HEAD' },
            body: 'Method Not Allowed',
        };
    }

    const mediaId = mediaRouteId(req);
    const asJson = wantsJson(req);
    const snapshot = readDeps(deps);
    if (!snapshot) {
        if (mediaId) return plainNotFound();
        if (asJson) return jsonNotFound();
        return handleShareHttpRequest(req, deps.lookup, deps.resolveBucketName);
    }

    const shareId = extractShareIdFromRequest(req);
    if (!isValidShareId(shareId)) {
        if (mediaId) return plainNotFound();
        if (asJson) return jsonNotFound();
        return handleShareHttpRequest(req, deps.lookup, deps.resolveBucketName);
    }
    const doc = await deps.lookup.getById(shareId);
    if (!doc || !isShareSnapshotDoc(doc)) {
        if (mediaId) return plainNotFound();
        if (asJson) return jsonNotFound();
        return handleShareHttpRequest(req, { getById: async () => doc }, deps.resolveBucketName);
    }

    if (mediaId) {
        const media = await decryptShareSnapshotMedia(shareId, doc, mediaId, snapshot);
        if (!media) return plainNotFound();
        return {
            status: 200,
            headers: {
                'Content-Type': media.mime,
                'Content-Security-Policy': "default-src 'none'; sandbox",
                'Cache-Control': 'no-store',
                'X-Content-Type-Options': 'nosniff',
            },
            body: '',
            bodyBytes: media.bytes,
        };
    }

    if (asJson) {
        const json = await loadShareSnapshotJson(shareId, doc, snapshot);
        if (!json) return jsonNotFound();
        return {
            status: 200,
            headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' },
            body: JSON.stringify(json),
        };
    }

    const nonce = randomBytes(16).toString('base64');
    const headers = buildShareSecurityHeaders(nonce);
    const payloadJson = await decryptShareSnapshotPayload(shareId, doc, snapshot);
    if (payloadJson === null) {
        return { status: 404, headers, body: renderShareNotFoundPage(nonce) };
    }
    let sharedChat: unknown;
    try {
        sharedChat = JSON.parse(payloadJson);
    } catch {
        return { status: 404, headers, body: renderShareNotFoundPage(nonce) };
    }
    const mediaUrls: Record<string, string> = {};
    const entries = Array.isArray(doc.media) ? doc.media : [];
    for (const entry of entries) {
        if (entry && typeof entry === 'object') {
            const entryId = (entry as { id?: unknown }).id;
            if (typeof entryId === 'string') {
                mediaUrls[entryId] = `/share/${shareId}/media/${encodeURIComponent(entryId)}`;
            }
        }
    }
    return {
        status: 200,
        headers,
        body: renderSharePageHtml(
            {
                shareId,
                encryptedPayload: '',
                iv: '',
                storageBucket: deps.resolveBucketName(),
                deepLinkScheme: DEEP_LINK_SCHEME,
                sharedChat,
                mediaUrls,
            },
            nonce,
        ),
    };
}

export const share = onRequest(shareOptions, async (req, res) => {
    const response = await runShareHttpRequest(req, defaultShareFunctionDeps());

    Object.entries(response.headers).forEach(([header, value]) => {
        res.set(header, value);
    });
    res.status(response.status).send(response.bodyBytes ?? response.body);
});
