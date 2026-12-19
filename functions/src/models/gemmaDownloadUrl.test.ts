import { expect } from 'chai';
import 'mocha';
import type { CallableRequest } from 'firebase-functions/v2/https';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
    InMemoryCallableRateLimiter,
    resetCallableRateLimiterFactory,
    setCallableRateLimiterFactory,
} from '../security/callableGuard';
import { expectHttpsError } from '../sharedChatTestHelpers';
import {
    GEMMA_DOWNLOAD_FALLBACK_TTL_MILLIS,
    GEMMA_HF_REPO,
    GEMMA_HF_REVISION,
    gemmaDownloadCallOptions,
    handleResolveGemmaDownloadUrl,
    hfToken,
    parseSignedUrlExpiryMillis,
    readHfToken,
    resetGemmaSignedUrlResolverFactory,
    resolveGemmaDownloadUrl,
    ResolveGemmaDownloadUrlCallableDeps,
    ResolveGemmaDownloadUrlRequest,
    runResolveGemmaDownloadUrl,
    validateGemmaFileName,
} from './gemmaDownloadUrl';

const GEMMA_FILE = 'gemma-4-E4B-it.litertlm';
const FAKE_TOKEN = 'hf_test_token_value_must_never_leak';
const FAKE_URL = 'https://us.aws.cdn.hf.co/x?Expires=1796843902&Signature=s';

interface RecordedCall {
    repo: string;
    revision: string;
    fileName: string;
    token: string;
}

function makeDeps(
    overrides: Partial<ResolveGemmaDownloadUrlCallableDeps> = {},
    url: string = FAKE_URL,
): { deps: ResolveGemmaDownloadUrlCallableDeps; calls: RecordedCall[] } {
    const calls: RecordedCall[] = [];
    const deps: ResolveGemmaDownloadUrlCallableDeps = {
        resolver: {
            resolveSignedUrl: async (
                repo: string,
                revision: string,
                fileName: string,
                token: string,
            ) => {
                calls.push({ repo, revision, fileName, token });
                return url;
            },
        },
        token: FAKE_TOKEN,
        nowMs: 1_000_000,
        assertEntitled: async () => {},
        ...overrides,
    };
    return { deps, calls };
}

function makeRequest(
    uid: string | null,
    data: unknown = { fileName: GEMMA_FILE },
): CallableRequest<ResolveGemmaDownloadUrlRequest> {
    return {
        data,
        auth: uid === null ? undefined : { uid, token: {} },
        rawRequest: {},
    } as unknown as CallableRequest<ResolveGemmaDownloadUrlRequest>;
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

describe('resolveGemmaDownloadUrl callable boundary (Gen 2, ENC-1036 slice 2)', () => {
    beforeEach(() => {
        const limiter = new InMemoryCallableRateLimiter();
        setCallableRateLimiterFactory(() => limiter);
    });

    afterEach(() => {
        resetCallableRateLimiterFactory();
        resetGemmaSignedUrlResolverFactory();
    });

    it('pins the core service account, region, and HF_TOKEN secret in the callable options', () => {
        expect(CORE_FUNCTIONS_SERVICE_ACCOUNT).to.equal(
            'enclave-functions-core@enclave-497101.iam.gserviceaccount.com',
        );
        expect(gemmaDownloadCallOptions.serviceAccount).to.equal(
            CORE_FUNCTIONS_SERVICE_ACCOUNT,
        );
        expect(gemmaDownloadCallOptions.region).to.equal('us-central1');
        expect(gemmaDownloadCallOptions.secrets).to.deep.equal([hfToken]);
        expect((hfToken as unknown as { name: string }).name).to.equal('HF_TOKEN');
        expect(resolveGemmaDownloadUrl).to.be.a('function');
    });

    it('rejects unauthenticated callers', async () => {
        const { deps, calls } = makeDeps();
        await expectHttpsError(
            () => runResolveGemmaDownloadUrl(makeRequest(null), deps),
            'unauthenticated',
            'User must be logged in to download models.',
        );
        expect(calls).to.have.length(0);
    });

    it('propagates an entitlement failure and writes nothing', async () => {
        const { deps, calls } = makeDeps({
            assertEntitled: async () => {
                const err = new Error('Enclave subscription required.') as Error & {
                    code?: string;
                };
                err.code = 'permission-denied';
                throw err;
            },
        });
        await expectHttpsError(
            () => runResolveGemmaDownloadUrl(makeRequest('alice'), deps),
            'permission-denied',
            'Enclave subscription required.',
        );
        expect(calls).to.have.length(0);
    });

    it('returns url and expiry for entitled callers without leaking the token', async () => {
        const entitledFor: string[] = [];
        const { deps, calls } = makeDeps({
            assertEntitled: async (uid) => {
                entitledFor.push(uid);
            },
        });
        const result = await runResolveGemmaDownloadUrl(makeRequest('alice'), deps);
        expect(result.url).to.equal(FAKE_URL);
        expect(result.expiresAtMillis).to.equal(1796843902 * 1000);
        expect(JSON.stringify(result)).to.not.contain(FAKE_TOKEN);
        expect(entitledFor).to.deep.equal(['alice']);
        expect(calls).to.deep.equal([
            { repo: GEMMA_HF_REPO, revision: GEMMA_HF_REVISION, fileName: GEMMA_FILE, token: FAKE_TOKEN },
        ]);
    });

    it('rejects non-allowlisted files with invalid-argument', async () => {
        const { deps, calls } = makeDeps();
        await expectHttpsError(
            () =>
                runResolveGemmaDownloadUrl(
                    makeRequest('alice', { fileName: 'model_q4.onnx' }),
                    deps,
                ),
            'invalid-argument',
        );
        expect(calls).to.have.length(0);
    });

    it('throws failed-precondition when HF_TOKEN is not configured', async () => {
        const { deps, calls } = makeDeps({ token: '' });
        await expectHttpsError(
            () => runResolveGemmaDownloadUrl(makeRequest('alice'), deps),
            'failed-precondition',
            'Model downloads are not configured.',
        );
        expect(calls).to.have.length(0);
    });
});
