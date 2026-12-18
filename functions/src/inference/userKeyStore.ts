import { SecretManagerServiceClient } from '@google-cloud/secret-manager';
import { logger } from 'firebase-functions';

/**
 * ENC-980: per-user OpenRouter key storage. One immutable GCP Secret Manager
 * secret per minted key (id `openrouter-key-<uid>-<keyHash>`) holds the raw
 * minted key; raw keys never reach Firestore, logs, or responses.
 * Hash-addressed names keep concurrent rotations from overwriting each
 * other's secret: the CAS metadata flip is the only pointer change.
 */

export function openRouterUserSecretId(uid: string, keyHash: string): string {
    return `openrouter-key-${uid}-${keyHash}`;
}

const USER_SECRET_PREFIX = 'openrouter-key-';

export interface UserKeySecretSummary {
    uid: string;
    keyHash: string;
    createTimeMillis?: number;
}

/**
 * Parses a secret id `openrouter-key-<uid>-<keyHash>` by splitting at the
 * LAST hyphen (Firebase uids and OpenRouter hex hashes contain no hyphens).
 * Returns undefined for names outside the Enclave format; callers skip them.
 */
export function parseOpenRouterUserSecretId(
    secretId: string,
): { uid: string; keyHash: string } | undefined {
    if (!secretId.startsWith(USER_SECRET_PREFIX)) {
        return undefined;
    }
    const remainder = secretId.slice(USER_SECRET_PREFIX.length);
    const split = remainder.lastIndexOf('-');
    if (split <= 0 || split === remainder.length - 1) {
        return undefined;
    }
    const uid = remainder.slice(0, split);
    const keyHash = remainder.slice(split + 1);
    if (uid.includes('/') || keyHash.includes('/')) {
        return undefined;
    }
    return { uid, keyHash };
}

/**
 * Fails loudly at first use when the Secret Manager project is unconfigured,
 * instead of silently addressing secrets under an empty project id.
 */
export function assertSecretManagerProjectId(projectId: string | undefined): string {
    if (!projectId) {
        throw new Error(
            'GCLOUD_PROJECT is not set: cannot address Secret Manager user-key secrets.',
        );
    }
    return projectId;
}

function timestampToMillis(timestamp: unknown): number | undefined {
    if (timestamp === null || typeof timestamp !== 'object') {
        return undefined;
    }
    const { seconds, nanos } = timestamp as { seconds?: unknown; nanos?: unknown };
    const secondsNumber =
        typeof seconds === 'string' ? Number(seconds) : typeof seconds === 'number' ? seconds : undefined;
    if (secondsNumber === undefined || !Number.isFinite(secondsNumber)) {
        return undefined;
    }
    const nanosNumber =
        typeof nanos === 'number' && Number.isFinite(nanos) ? nanos : 0;
    return secondsNumber * 1000 + Math.floor(nanosNumber / 1_000_000);
}

export interface UserKeySecretStore {
    get(uid: string, keyHash: string): Promise<string | undefined>;
    put(uid: string, keyHash: string, rawKey: string): Promise<void>;
    delete(uid: string, keyHash: string): Promise<void>;
    listUserKeySecrets(): Promise<UserKeySecretSummary[]>;
}

export class InMemoryUserKeySecretStore implements UserKeySecretStore {
    private readonly secrets = new Map<string, string>();
    private readonly createTimes = new Map<string, number>();

    async get(uid: string, keyHash: string): Promise<string | undefined> {
        return this.secrets.get(openRouterUserSecretId(uid, keyHash));
    }

    async put(uid: string, keyHash: string, rawKey: string): Promise<void> {
        const secretId = openRouterUserSecretId(uid, keyHash);
        this.secrets.set(secretId, rawKey);
        this.createTimes.set(secretId, Date.now());
    }

    async delete(uid: string, keyHash: string): Promise<void> {
        const secretId = openRouterUserSecretId(uid, keyHash);
        this.secrets.delete(secretId);
        this.createTimes.delete(secretId);
    }

    async listUserKeySecrets(): Promise<UserKeySecretSummary[]> {
        const summaries: UserKeySecretSummary[] = [];
        for (const secretId of this.secrets.keys()) {
            const parsed = parseOpenRouterUserSecretId(secretId);
            if (!parsed) {
                continue;
            }
            const summary: UserKeySecretSummary = { ...parsed };
            const createTimeMillis = this.createTimes.get(secretId);
            if (createTimeMillis !== undefined) {
                summary.createTimeMillis = createTimeMillis;
            }
            summaries.push(summary);
        }
        return summaries;
    }
}

function grpcCode(error: unknown): number | undefined {
    const code = (error as { code?: unknown } | null | undefined)?.code;
    return typeof code === 'number' ? code : undefined;
}

const GRPC_NOT_FOUND = 5;
const GRPC_ALREADY_EXISTS = 6;

export function createSecretManagerUserKeyStore(deps: {
    projectId: string;
    client?: SecretManagerServiceClient;
}): UserKeySecretStore {
    const client = deps.client ?? new SecretManagerServiceClient();
    const parent = `projects/${deps.projectId}`;
    const secretName = (uid: string, keyHash: string): string =>
        `${parent}/secrets/${openRouterUserSecretId(uid, keyHash)}`;

    return {
        async get(uid, keyHash) {
            try {
                const [response] = await client.accessSecretVersion({
                    name: `${secretName(uid, keyHash)}/versions/latest`,
                });
                const data = response.payload?.data;
                if (data === undefined || data === null) {
                    return undefined;
                }
                const value = Buffer.isBuffer(data) ? data.toString('utf8') : String(data);
                return value.length > 0 ? value : undefined;
            } catch (error) {
                if (grpcCode(error) === GRPC_NOT_FOUND) {
                    return undefined;
                }
                throw error;
            }
        },
        async put(uid, keyHash, rawKey) {
            const name = secretName(uid, keyHash);
            try {
                await client.addSecretVersion({
                    parent: name,
                    payload: { data: Buffer.from(rawKey, 'utf8') },
                });
                return;
            } catch (error) {
                if (grpcCode(error) !== GRPC_NOT_FOUND) {
                    throw error;
                }
            }
            try {
                await client.createSecret({
                    parent,
                    secretId: openRouterUserSecretId(uid, keyHash),
                    secret: { replication: { automatic: {} } },
                });
            } catch (error) {
                if (grpcCode(error) !== GRPC_ALREADY_EXISTS) {
                    throw error;
                }
            }
            await client.addSecretVersion({
                parent: name,
                payload: { data: Buffer.from(rawKey, 'utf8') },
            });
        },
        async delete(uid, keyHash) {
            try {
                await client.deleteSecret({ name: secretName(uid, keyHash) });
            } catch (error) {
                if (grpcCode(error) !== GRPC_NOT_FOUND) {
                    throw error;
                }
            }
        },
        async listUserKeySecrets() {
            const summaries: UserKeySecretSummary[] = [];
            for await (const secret of client.listSecretsAsync({ parent })) {
                const secretId = secret.name?.split('/').pop();
                if (!secretId || !secretId.startsWith(USER_SECRET_PREFIX)) {
                    // Another project's secret (e.g. the management key):
                    // not ours to warn about daily.
                    continue;
                }
                const parsed = parseOpenRouterUserSecretId(secretId);
                if (!parsed) {
                    // Never acted on; log only an 8-char suffix for correlation.
                    logger.warn('key reconciliation: unparseable secret name skipped', {
                        secretIdSuffix: secretId.slice(-8),
                    });
                    continue;
                }
                const summary: UserKeySecretSummary = { ...parsed };
                const createTimeMillis = timestampToMillis(secret.createTime);
                if (createTimeMillis !== undefined) {
                    summary.createTimeMillis = createTimeMillis;
                }
                summaries.push(summary);
            }
            return summaries;
        },
    };
}
