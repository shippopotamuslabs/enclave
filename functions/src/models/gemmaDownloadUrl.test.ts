import { expect } from 'chai';
import 'mocha';
import functionsTest from 'firebase-functions-test';
// eslint-disable-next-line @typescript-eslint/no-var-requires
const adminLib = require('firebase-admin');

let firestoreStubbed = false;

function stubAdminFirestore(fake: () => unknown): void {
    Object.defineProperty(adminLib, 'firestore', {
        value: fake,
        configurable: true,
        writable: true,
        enumerable: true,
    });
    firestoreStubbed = true;
}
import {
    resetEntitlementFirestoreGetter,
    setEntitlementFirestoreGetter,
} from '../entitlement/assertEntitled';
import {
    InMemoryCallableRateLimiter,
    resetCallableRateLimiterFactory,
    setCallableRateLimiterFactory,
} from '../security/callableGuard';
import { resolveGemmaDownloadUrl } from './gemmaDownloadUrl';
import {
    GEMMA_DOWNLOAD_FALLBACK_TTL_MILLIS,
    GEMMA_HF_REPO,
    GEMMA_HF_REVISION,
    handleResolveGemmaDownloadUrl,
    parseSignedUrlExpiryMillis,
    readHfToken,
    resetGemmaSignedUrlResolverFactory,
    setGemmaSignedUrlResolverFactory,
    validateGemmaFileName,
} from './gemmaDownloadUrl';

const testEnv = functionsTest();
const wrappedResolve = testEnv.wrap(resolveGemmaDownloadUrl);

const authed = (uid: string): unknown => ({ auth: { uid } });
const GEMMA_FILE = 'gemma-4-E4B-it.litertlm';
const FAKE_TOKEN = 'hf_test_token_value_must_never_leak';

interface RecordedCall {
    repo: string;
    revision: string;
    fileName: string;
    token: string;
}

function useFakeResolver(url = 'https://us.aws.cdn.hf.co/xet/object?Expires=1796843902&Signature=test'): {
    calls: RecordedCall[];
} {
    const calls: RecordedCall[] = [];
    setGemmaSignedUrlResolverFactory(() => ({
        resolveSignedUrl: async (repo: string, revision: string, fileName: string, token: string) => {
            calls.push({ repo, revision, fileName, token });
            return url;
        },
    }));
    return { calls };
}

async function expectCode(
    call: () => Promise<unknown>,
    code: string,
    message?: string,
): Promise<void> {
    try {
        await call();
        expect.fail('Should have thrown');
    } catch (e: unknown) {
        const error = e as { code?: string; message?: string };
        expect(error.code).to.equal(code);
        if (message !== undefined) {
            expect(error.message).to.equal(message);
        }
    }
}

describe('validateGemmaFileName', () => {
    it('accepts the allowlisted Gemma file', () => {
        expect(validateGemmaFileName(GEMMA_FILE)).to.equal(GEMMA_FILE);
    });

    it('rejects empty, missing, and non-string file names', async () => {
        for (const bad of [undefined, null, '', 42, {}]) {
            await expectCode(async () => validateGemmaFileName(bad), 'invalid-argument');
        }
    });

    it('rejects paths, traversal, case variants, and non-allowlisted files', async () => {
        for (const bad of [
            '../gemma-4-E4B-it.litertlm',
            'dir/gemma-4-E4B-it.litertlm',
            'GEMMA-4-E4B-IT.LITERTLM',
            'model_q4.onnx',
            'chat_title_generator/tokenizer.json',
            'gemma-4-E4B-it.litertlm.bak',
        ]) {
            await expectCode(async () => validateGemmaFileName(bad), 'invalid-argument');
        }
    });
});

describe('readHfToken', () => {
    it('returns the trimmed token when configured', () => {
        expect(readHfToken({ HF_TOKEN: '  tok  ' } as NodeJS.ProcessEnv)).to.equal('tok');
    });

    it('throws failed-precondition when the token is missing or blank', async () => {
        await expectCode(async () => readHfToken({} as NodeJS.ProcessEnv), 'failed-precondition');
        await expectCode(
            async () => readHfToken({ HF_TOKEN: '   ' } as NodeJS.ProcessEnv),
            'failed-precondition',
        );
    });
});

describe('parseSignedUrlExpiryMillis', () => {
    it('parses the Expires epoch-seconds param', () => {
        const url = 'https://us.aws.cdn.hf.co/x?Expires=1796843902&Signature=s';
        expect(parseSignedUrlExpiryMillis(url, 1_000_000)).to.equal(1796843902 * 1000);
    });

    it('falls back to now + fallback TTL when Expires is missing or garbage', () => {
        expect(parseSignedUrlExpiryMillis('https://us.aws.cdn.hf.co/x?Signature=s', 1_000_000)).to.equal(
            1_000_000 + GEMMA_DOWNLOAD_FALLBACK_TTL_MILLIS,
        );
        expect(parseSignedUrlExpiryMillis('https://us.aws.cdn.hf.co/x?Expires=soon', 1_000_000)).to.equal(
            1_000_000 + GEMMA_DOWNLOAD_FALLBACK_TTL_MILLIS,
        );
        expect(parseSignedUrlExpiryMillis('not a url', 1_000_000)).to.equal(
            1_000_000 + GEMMA_DOWNLOAD_FALLBACK_TTL_MILLIS,
        );
    });
});

describe('handleResolveGemmaDownloadUrl', () => {
    it('resolves via the pinned repo/revision and stamps expiry from Expires', async () => {
        const calls: RecordedCall[] = [];
        const result = await handleResolveGemmaDownloadUrl(GEMMA_FILE, {
            resolver: {
                resolveSignedUrl: async (repo: string, revision: string, fileName: string, token: string) => {
                    calls.push({ repo, revision, fileName, token });
                    return 'https://us.aws.cdn.hf.co/x?Expires=1796843902&Signature=s';
                },
            },
            token: FAKE_TOKEN,
            nowMs: 1_000_000,
        });
        expect(result).to.deep.equal({
            url: 'https://us.aws.cdn.hf.co/x?Expires=1796843902&Signature=s',
            expiresAtMillis: 1796843902 * 1000,
        });
        expect(calls).to.deep.equal([
            { repo: GEMMA_HF_REPO, revision: GEMMA_HF_REVISION, fileName: GEMMA_FILE, token: FAKE_TOKEN },
        ]);
        expect(JSON.stringify(result)).to.not.contain(FAKE_TOKEN);
    });
});

describe('resolveGemmaDownloadUrl callable boundary (wrap)', () => {
    const savedToken = process.env.HF_TOKEN;

    beforeEach(() => {
        const limiter = new InMemoryCallableRateLimiter();
        setCallableRateLimiterFactory(() => limiter);
        process.env.HF_TOKEN = FAKE_TOKEN;
    });

    afterEach(() => {
        resetEntitlementFirestoreGetter();
        resetCallableRateLimiterFactory();
        resetGemmaSignedUrlResolverFactory();
        if (savedToken === undefined) delete process.env.HF_TOKEN;
        else process.env.HF_TOKEN = savedToken;
        if (firestoreStubbed) {
            delete adminLib.firestore;
            firestoreStubbed = false;
        }
    });

    after(() => {
        testEnv.cleanup();
    });

    it('rejects unauthenticated callers', async () => {
        useFakeResolver();
        await expectCode(
            () => wrappedResolve({ fileName: GEMMA_FILE }, {} as never),
            'unauthenticated',
        );
    });

    it('rejects non-entitled callers with the subscription message', async () => {
        useFakeResolver();
        setEntitlementFirestoreGetter(async () => undefined);
        await expectCode(
            () => wrappedResolve({ fileName: GEMMA_FILE }, authed('alice') as never),
            'permission-denied',
            'Enclave subscription required.',
        );
    });

    it('returns url and expiry for entitled callers without leaking the token', async () => {
        const { calls } = useFakeResolver('https://us.aws.cdn.hf.co/x?Expires=1796843902&Signature=s');
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'stripe' ? { active: true } : undefined,
        );
        stubAdminFirestore(() => ({
            collection: () => ({
                doc: () => ({ set: async () => undefined }),
            }),
        }));
        const result = (await wrappedResolve(
            { fileName: GEMMA_FILE },
            authed('alice') as never,
        )) as { url: string; expiresAtMillis: number };
        expect(result.url).to.equal('https://us.aws.cdn.hf.co/x?Expires=1796843902&Signature=s');
        expect(result.expiresAtMillis).to.equal(1796843902 * 1000);
        expect(JSON.stringify(result)).to.not.contain(FAKE_TOKEN);
        expect(calls).to.deep.equal([
            { repo: GEMMA_HF_REPO, revision: GEMMA_HF_REVISION, fileName: GEMMA_FILE, token: FAKE_TOKEN },
        ]);
    });

    it('rejects non-allowlisted files with invalid-argument', async () => {
        useFakeResolver();
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'stripe' ? { active: true } : undefined,
        );
        await expectCode(
            () => wrappedResolve({ fileName: 'model_q4.onnx' }, authed('alice') as never),
            'invalid-argument',
        );
    });

    it('throws failed-precondition when HF_TOKEN is not configured', async () => {
        delete process.env.HF_TOKEN;
        useFakeResolver();
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'stripe' ? { active: true } : undefined,
        );
        await expectCode(
            () => wrappedResolve({ fileName: GEMMA_FILE }, authed('alice') as never),
            'failed-precondition',
        );
    });
});
