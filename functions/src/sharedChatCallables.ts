import * as admin from 'firebase-admin';
import { onCall, CallableRequest } from 'firebase-functions/v2/https';
import { randomUUID } from 'node:crypto';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import { assertUserEntitled } from './entitlement/assertEntitled';
import {
    GuardedCallableV2Request,
    requireGuardedCallerV2,
} from './security/callableGuard';
import {
    createFirestoreSharedChatRepository,
    handleInitSharedChatUpload,
    handleUploadSharedChat,
    SharedChatRepository,
    UploadSharedChatRequest,
} from './sharedChatUpload';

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

async function runSharedChatCall<T>(
    req: GuardedCallableV2Request,
    deps: SharedChatCallableDeps,
    operation: (uid: string, deps: SharedChatCallableDeps) => Promise<T>,
): Promise<T> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to share chats.',
        beforeRateLimit: (callerUid) => deps.assertEntitled(callerUid),
    });
    return operation(uid, deps);
}

export async function runInitSharedChatUpload(
    req: CallableRequest<unknown>,
    deps: SharedChatCallableDeps,
): Promise<{ shareId: string; shareUrl: string }> {
    return runSharedChatCall(req, deps, (uid, d) =>
        handleInitSharedChatUpload(uid, d.repository, {
            generateShareId: d.generateShareId,
        }),
    );
}

export async function runUploadSharedChat(
    req: CallableRequest<UploadSharedChatRequest>,
    deps: SharedChatCallableDeps,
): Promise<{ shareId: string; shareUrl: string }> {
    return runSharedChatCall(req, deps, (uid, d) =>
        handleUploadSharedChat(req.data, uid, d.repository, {
            generateShareId: d.generateShareId,
        }),
    );
}

export const initSharedChatUpload = onCall<unknown>(
    sharedChatCallOptions,
    (req) => runInitSharedChatUpload(req, defaultSharedChatCallableDeps()),
);

export const uploadSharedChat = onCall<UploadSharedChatRequest>(
    sharedChatCallOptions,
    (req) => runUploadSharedChat(req, defaultSharedChatCallableDeps()),
);
