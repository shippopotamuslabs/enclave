import * as admin from 'firebase-admin';
import { onRequest } from 'firebase-functions/v2/https';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import { createFirestoreSharedChatDocumentLookup } from './sharedChatUpload';
import {
    handleShareHttpRequest,
    ShareDocumentLookup,
    ShareHttpRequest,
    ShareHttpResponse,
} from './sharePage';

export const shareOptions = {
    region: 'us-central1',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
    invoker: 'public',
};

export interface ShareFunctionDeps {
    lookup: ShareDocumentLookup;
    resolveBucketName: () => string;
}

export interface ShareHttpRequestLike extends ShareHttpRequest {
    method?: string;
}

function defaultShareFunctionDeps(): ShareFunctionDeps {
    const sharedChatLookup = createFirestoreSharedChatDocumentLookup(admin.firestore());
    return {
        lookup: {
            getById: async (shareId) => {
                const doc = await sharedChatLookup.getById(shareId);
                return doc ? { ...doc } : null;
            },
        },
        resolveBucketName: () => admin.storage().bucket().name,
    };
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

    return handleShareHttpRequest(req, deps.lookup, deps.resolveBucketName);
}

export const share = onRequest(shareOptions, async (req, res) => {
    const response = await runShareHttpRequest(req, defaultShareFunctionDeps());

    Object.entries(response.headers).forEach(([header, value]) => {
        res.set(header, value);
    });
    res.status(response.status).send(response.body);
});
