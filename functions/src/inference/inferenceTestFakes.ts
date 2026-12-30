import { expect } from 'chai';
import { logger } from 'firebase-functions';
import {
    OpenRouterKeyInfo,
    OpenRouterKeySummary,
    OpenRouterManagementClient,
    OpenRouterManagementError,
} from './openRouterKeysClient';
import {
    InMemoryUserKeySecretStore,
    openRouterUserSecretId,
    UserKeySecretSummary,
} from './userKeyStore';

/**
 * Shared fakes for keyProvisioning.test.ts and keyReconciliation.test.ts.
 * The management fake serves both mint-order assertions (create/update/logs)
 * and sweep assertions (infos, patches, upstream listing).
 */
export class FakeManagementClient implements OpenRouterManagementClient {
    log: string[];
    infos = new Map<string, OpenRouterKeyInfo>();
    infoErrors = new Map<string, Error>();
    upstreamKeys: OpenRouterKeySummary[] = [];
    patches: { hash: string; patch: { limitUsd?: number; disabled?: boolean } }[] = [];
    listKeysError: Error | undefined;
    mintCount = 0;
    failCreate = false;
    failDeleteOld = false;
    updateKeyError: Error | undefined;
    createGate: Promise<void> | undefined;
    private sequence = 0;

    constructor(log: string[] = []) {
        this.log = log;
    }

    async createKey(params: {
        name: string;
        limitUsd: number;
    }): Promise<{ rawKey: string; hash: string }> {
        this.log.push(`create:${params.name}:${params.limitUsd}`);
        if (this.createGate) {
            await this.createGate;
        }
        if (this.failCreate) {
            throw new Error('upstream create failed with secret body');
        }
        this.mintCount += 1;
        this.sequence += 1;
        const hash = `hash_${this.sequence}`;
        this.infos.set(hash, {
            hash,
            limitUsd: params.limitUsd,
            usageMicroUsd: 0,
            usageMonthlyMicroUsd: 0,
            disabled: false,
        });
        return { rawKey: `sk-or-raw-${this.sequence}`, hash };
    }

    async getKeyInfo(hash: string): Promise<OpenRouterKeyInfo> {
        this.log.push(`getKeyInfo:${hash}`);
        const error = this.infoErrors.get(hash);
        if (error) {
            throw error;
        }
        const info = this.infos.get(hash);
        if (!info) {
            throw new OpenRouterManagementError(
                'OpenRouter management request failed (status 404).',
                404,
            );
        }
        return info;
    }

    async listKeys(): Promise<OpenRouterKeySummary[]> {
        if (this.listKeysError) {
            throw this.listKeysError;
        }
        return this.upstreamKeys.map((key) => ({ ...key }));
    }

    async updateKey(
        hash: string,
        patch: { limitUsd?: number; disabled?: boolean },
    ): Promise<void> {
        this.patches.push({ hash, patch });
        this.log.push(
            `update:${hash}:limit=${String(patch.limitUsd)}:disabled=${String(patch.disabled)}`,
        );
        if (this.updateKeyError) {
            throw this.updateKeyError;
        }
    }

    async deleteKey(hash: string): Promise<void> {
        this.log.push(`delete:${hash}`);
        if (this.failDeleteOld) {
            throw new Error('delete failed');
        }
        this.infos.delete(hash);
        this.upstreamKeys = this.upstreamKeys.filter((key) => key.hash !== hash);
    }
}

/** In-memory secret store with seedable create times for orphan-age tests. */
export class FakeSecretStore extends InMemoryUserKeySecretStore {
    private readonly seededCreateTimes = new Map<string, number | undefined>();

    constructor(private readonly log: string[] = []) {
        super();
    }

    seed(uid: string, keyHash: string, createTimeMillis?: number): void {
        this.seededCreateTimes.set(openRouterUserSecretId(uid, keyHash), createTimeMillis);
        void this.put(uid, keyHash, 'sk-or-raw');
    }

    override async delete(uid: string, keyHash: string): Promise<void> {
        this.log.push(`secret-delete:${uid}:${keyHash}`);
        this.seededCreateTimes.delete(openRouterUserSecretId(uid, keyHash));
        await super.delete(uid, keyHash);
    }

    override async listUserKeySecrets(): Promise<UserKeySecretSummary[]> {
        const summaries = await super.listUserKeySecrets();
        for (const summary of summaries) {
            const secretId = openRouterUserSecretId(summary.uid, summary.keyHash);
            if (!this.seededCreateTimes.has(secretId)) {
                continue;
            }
            const createTimeMillis = this.seededCreateTimes.get(secretId);
            if (createTimeMillis === undefined) {
                delete summary.createTimeMillis;
            } else {
                summary.createTimeMillis = createTimeMillis;
            }
        }
        return summaries;
    }
}

export interface CapturedWarnLog {
    msg: unknown;
    meta: Record<string, unknown>;
}

/**
 * Runs `fn` with `logger.warn` stubbed to capture {msg, meta} entries,
 * restoring the original warn even when `fn` throws. `fn` receives the
 * live capture array so callers can assert on entries inside the
 * callback; the returned `result` and `logged` support callers that
 * assert after the callback completes.
 */
export async function captureWarnLogs<T>(
    fn: (logged: CapturedWarnLog[]) => Promise<T> | T,
): Promise<{ result: T; logged: CapturedWarnLog[] }> {
    const logged: CapturedWarnLog[] = [];
    const origWarn = logger.warn;
    (logger as { warn: typeof logger.warn }).warn = ((
        msg: unknown,
        meta: Record<string, unknown>,
    ) => {
        logged.push({ msg, meta });
    }) as typeof logger.warn;
    try {
        return { result: await fn(logged), logged };
    } finally {
        (logger as { warn: typeof logger.warn }).warn = origWarn;
    }
}

/**
 * Asserts the shared ENC-1327 gate-rejection log pair (missing bearer,
 * then verify failed with `authErrorCode`) under `msg`, with optional
 * call-site extras (e.g. `operation`) first in each meta. Returns the
 * matched entries so callers can keep token-absence assertions.
 */
export function expectGateRejectionLogs(
    logged: CapturedWarnLog[],
    msg: string,
    authErrorCode: string,
    extra?: Record<string, unknown>,
): CapturedWarnLog[] {
    const gateLogs = logged.filter((entry) => entry.msg === msg);
    expect(gateLogs).to.have.lengthOf(2);
    expect(gateLogs[0]!.meta).to.deep.equal({
        ...(extra ?? {}),
        status: 401,
        gateCode: 'unauthenticated',
        reason: 'missing_bearer',
    });
    expect(gateLogs[1]!.meta).to.deep.equal({
        ...(extra ?? {}),
        status: 401,
        gateCode: 'unauthenticated',
        reason: 'verify_failed',
        authErrorCode,
    });
    return gateLogs;
}
