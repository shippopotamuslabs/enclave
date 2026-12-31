import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { USER_CONTENT_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import { KmsEnvelopeClient } from '../inference/byokKms';
import { parseRequestJson, runByokGate } from '../inference/byokShared';
import { CallableRateLimiter, enforceCallableRateLimit } from '../security/callableGuard';
import {
    HttpProxyRequestLike, HttpProxyResponseLike, sendError, verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { decryptUserContent, encryptUserContent, withUserDek } from './contentEnvelope';
import { ContentDocStore, createFirestoreContentDocStore } from './contentDocStore';
import { createFirestoreUserDekStore, enrollUserDek, UserDekStore } from './userDekStore';
import { getDefaultUserContentKms } from './userContentKms';

/**
 * ENC-1362: user-content HTTP handlers (enroll/encrypt/decrypt) + wiring.
 * Content functions gate on ID-token auth + entitlement + rate limit.
 */

const CONTENT_COLLECTIONS = ['messages'] as const;
type ContentCollection = (typeof CONTENT_COLLECTIONS)[number];

const ENTITY_ID_RE = /^[A-Za-z0-9_-]{1,128}$/;
const FIELD_RE = /^[a-z][A-Za-z0-9]{0,31}$/;
const MAX_PLAINTEXT_CHARS = 65536;
const DEFAULT_FIELD = 'body';

function isContentCollection(value: unknown): value is ContentCollection {
    return typeof value === 'string' && (CONTENT_COLLECTIONS as readonly string[]).includes(value);
}

function isValidEntityId(value: unknown): value is string {
    return typeof value === 'string' && ENTITY_ID_RE.test(value);
}

function isValidField(value: unknown): value is string {
    // Reserved keys would clobber hash/timestamp siblings written beside the seal.
    return typeof value === 'string' && FIELD_RE.test(value) &&
        value !== 'contentUpdatedAtMs' && !value.endsWith('ContentHashSha3Hex');
}

export interface ContentFunctionsDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    dekStore: UserDekStore;
    docStore: ContentDocStore;
    kms: KmsEnvelopeClient;
    nowMs: () => number;
}

const GATE_MESSAGES = {
    unauthenticated: 'User must be logged in to use user content.',
    rateLimited: 'User content rate limit exceeded. Please try again later.',
};

/** POST check + gate + labeled 500 on body failure, shared by all handlers. */
async function runContentHandler(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
    logLabel: string,
    handler: (uid: string) => Promise<void>,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    let uid: string | undefined;
    try {
        uid = await runByokGate(req, res, {
            verifyIdToken: deps.verifyIdToken,
            assertEntitled: deps.assertEntitled,
            rateLimiter: deps.rateLimiter,
            nowMs: deps.nowMs,
        }, GATE_MESSAGES);
    } catch {
        logger.error(logLabel + ' gate failed', { uid: 'unknown' });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    if (uid === undefined) {
        return;
    }
    try {
        await handler(uid);
    } catch {
        logger.error(logLabel, { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

/** Sends 409 not_enrolled and returns undefined when no wrapped DEK exists. */
async function requireWrapped(
    deps: ContentFunctionsDeps, uid: string, res: HttpProxyResponseLike,
): Promise<string | undefined> {
    const wrapped = await deps.dekStore.getWrappedDek(uid);
    if (!wrapped) {
        sendError(res, 409, 'not_enrolled', 'User content is not enrolled.');
    }
    return wrapped;
}

interface ContentTarget {
    collection: ContentCollection;
    entityId: string;
    field: string;
}

function parseTarget(body: Record<string, unknown> | undefined): ContentTarget | undefined {
    if (!body || !isContentCollection(body.collection) || !isValidEntityId(body.entityId)) {
        return undefined;
    }
    if (body.field !== undefined && !isValidField(body.field)) {
        return undefined;
    }
    return {
        collection: body.collection,
        entityId: body.entityId,
        field: typeof body.field === 'string' ? body.field : DEFAULT_FIELD,
    };
}

export async function handleUserContentEnroll(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: enrollment failed', async (uid) => {
        const { created } = await enrollUserDek(deps.dekStore, deps.kms, uid, deps.nowMs);
        res.status(200).json({ enrolled: true, created });
    });
}

export async function handleUserContentEncrypt(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: encrypt failed', async (uid) => {
        const body = parseRequestJson(req);
        const target = parseTarget(body);
        const plaintext = body?.plaintext;
        if (
            !target ||
            typeof plaintext !== 'string' ||
            plaintext.length === 0 ||
            plaintext.length > MAX_PLAINTEXT_CHARS
        ) {
            sendError(res, 400, 'invalid_request', 'Invalid user content encrypt request.');
            return;
        }
        const wrapped = await requireWrapped(deps, uid, res);
        if (!wrapped) return;
        const { collection, entityId, field } = target;
        const { envelope, contentHashSha3Hex } = await withUserDek(deps.kms, wrapped, (dek) =>
            encryptUserContent(dek, { uid, collection, field, entityId }, plaintext),
        );
        await deps.docStore.putField(
            uid, collection, entityId, field, envelope, contentHashSha3Hex, deps.nowMs(),
        );
        res.status(200).json({ collection, entityId, field, contentHashSha3Hex });
    });
}

export async function handleUserContentDecrypt(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ContentFunctionsDeps,
): Promise<void> {
    await runContentHandler(req, res, deps, 'user content: decrypt failed', async (uid) => {
        const target = parseTarget(parseRequestJson(req));
        if (!target) {
            sendError(res, 400, 'invalid_request', 'Invalid user content decrypt request.');
            return;
        }
        const { collection, entityId, field } = target;
        const stored = await deps.docStore.getField(uid, collection, entityId, field);
        if (!stored) {
            sendError(res, 404, 'content_not_found', 'User content not found.');
            return;
        }
        const wrapped = await requireWrapped(deps, uid, res);
        if (!wrapped) return;
        let stage: 'unwrap' | 'decrypt' = 'unwrap';
        let plaintext: string;
        try {
            plaintext = await withUserDek(deps.kms, wrapped, (dek) => {
                stage = 'decrypt';
                return decryptUserContent(dek, { uid, collection, field, entityId }, stored.envelope)
                    .toString('utf8');
            });
        } catch {
            if (stage === 'unwrap') {
                logger.error('user content: decrypt unwrap failed', { uid, collection, entityId, field });
                sendError(res, 500, 'internal', 'Internal error.');
            } else {
                logger.warn('user content: decrypt failed', { uid, collection, entityId, field });
                sendError(res, 400, 'decrypt_failed', 'User content decryption failed.');
            }
            return;
        }
        res.status(200).json({ plaintext });
    });
}

function defaultContentFunctionsDeps(): ContentFunctionsDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) => enforceCallableRateLimit(uid, policy, nowMs),
        },
        dekStore: createFirestoreUserDekStore(admin.firestore()),
        docStore: createFirestoreContentDocStore(admin.firestore()),
        kms: getDefaultUserContentKms(),
        nowMs: () => Date.now(),
    };
}

// ENC-1382: dedicated SA holds roles/datastore.user + roles/firebaseauth.viewer
// plus KMS cryptoKeyEncrypterDecrypter on user-content-key only.
export const contentFunctionOptions = {
    region: 'us-central1',
    invoker: 'public' as const,
    timeoutSeconds: 60,
    serviceAccount: USER_CONTENT_SERVICE_ACCOUNT,
};

/** Fixed options, fresh default deps per request. */
type ContentHandler = (
    req: HttpProxyRequestLike, res: HttpProxyResponseLike, deps: ContentFunctionsDeps,
) => Promise<void>;

function contentFunction(handler: ContentHandler) {
    return onRequest(contentFunctionOptions, async (req, res) => {
        await handler(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultContentFunctionsDeps(),
        );
    });
}

export const userContentEnroll = contentFunction(handleUserContentEnroll);
export const userContentEncrypt = contentFunction(handleUserContentEncrypt);
export const userContentDecrypt = contentFunction(handleUserContentDecrypt);
