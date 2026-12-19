import { expect } from 'chai';
import type { CallableRequest } from 'firebase-functions/v2/https';

export const VALID_SHARE_ID = '550e8400-e29b-41d4-a716-446655440000';
export const VALID_SHARE_ID_2 = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
export const VALID_PAYLOAD = Buffer.from('encrypted-chat-payload').toString('base64');
export const VALID_IV = Buffer.alloc(12, 7).toString('base64');
export const VALID_SALT = Buffer.alloc(16, 3).toString('base64');

export function makeCallableRequest<T>(
    uid: string | null,
    data: unknown,
    token: Record<string, unknown> = {},
): CallableRequest<T> {
    return {
        data,
        auth: uid === null ? undefined : { uid, token },
        rawRequest: {},
    } as unknown as CallableRequest<T>;
}

export async function expectHttpsError(
    fn: () => Promise<unknown>,
    expectedCode: string,
    messageSubstring?: string,
): Promise<void> {
    try {
        await fn();
        expect.fail(`Expected HttpsError(${expectedCode}) to be thrown`);
    } catch (e: unknown) {
        const error = e as { code?: string; message?: string };
        expect(error.code).to.equal(expectedCode);
        if (messageSubstring) {
            expect(error.message).to.include(messageSubstring);
        }
    }
}
