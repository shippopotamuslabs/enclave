import * as admin from 'firebase-admin';
import { onCall, CallableRequest } from 'firebase-functions/v2/https';
import { randomUUID } from 'node:crypto';
import { assertUserEntitled } from './entitlement/assertEntitled';
import { requireGuardedCallerV2 } from './security/callableGuard';
import {
    createFirestoreSharedChatRepository,
    handleInitSharedChatUpload,
    handleUploadSharedChat,
    SharedChatRepository,
    UploadSharedChatRequest,
} from './sharedChatUpload';

/**
 * Dedicated least-privilege identity for the core Gen 2 functions
 * (ENC-1036). This SA holds only roles/datastore.user plus per-secret
 * accessor on the core functions' own secrets; without a pin, Gen 2
 * functions run as the Compute default service account.
 */
export const CORE_FUNCTIONS_SERVICE_ACCOUNT =
    'enclave-functions-core@enclave-497101.iam.gserviceaccount.com';

export const sharedChatCallOptions = {
    region: 'us-central1',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
};

export interface SharedChatCallableDeps {
    repository: SharedChatRepository;
    assertEntitled: (uid: string) => Promise<void>;
    generateShareId: () => string;
}

function defaultSharedChatCallableDeps(): SharedChatCallableDeps {
    return {
        repository: createFirestoreSharedChatRepository(admin.firestore()),
        assertEntitled: assertUserEntitled,
        generateShareId: () => randomUUID(),
    };
}

export async function runInitSharedChatUpload(
    req: CallableRequest,
    deps: SharedChatCallableDeps,
): Promise<{ shareId: string; shareUrl: string }> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to share chats.',
        beforeRateLimit: (callerUid) => deps.assertEntitled(callerUid),
    });
    return handleInitSharedChatUpload(uid, deps.repository, {
        generateShareId: deps.generateShareId,
    });
}

export async function runUploadSharedChat(
    req: CallableRequest<UploadSharedChatRequest>,
    deps: SharedChatCallableDeps,
): Promise<{ shareId: string; shareUrl: string }> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to share chats.',
        beforeRateLimit: (callerUid) => deps.assertEntitled(callerUid),
    });
    return handleUploadSharedChat(req.data, uid, deps.repository, {
        generateShareId: deps.generateShareId,
    });
}

export const initSharedChatUpload = onCall(sharedChatCallOptions, (req) =>
    runInitSharedChatUpload(req, defaultSharedChatCallableDeps()),
);

export const uploadSharedChat = onCall(sharedChatCallOptions, (req) =>
    runUploadSharedChat(
        req as CallableRequest<UploadSharedChatRequest>,
        defaultSharedChatCallableDeps(),
    ),
);
