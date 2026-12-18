import { SecretManagerServiceClient } from '@google-cloud/secret-manager';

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

export interface UserKeySecretStore {
    get(uid: string, keyHash: string): Promise<string | undefined>;
    put(uid: string, keyHash: string, rawKey: string): Promise<void>;
    delete(uid: string, keyHash: string): Promise<void>;
}

export class InMemoryUserKeySecretStore implements UserKeySecretStore {
    private readonly secrets = new Map<string, string>();

    async get(uid: string, keyHash: string): Promise<string | undefined> {
        return this.secrets.get(openRouterUserSecretId(uid, keyHash));
    }

    async put(uid: string, keyHash: string, rawKey: string): Promise<void> {
        this.secrets.set(openRouterUserSecretId(uid, keyHash), rawKey);
    }

    async delete(uid: string, keyHash: string): Promise<void> {
        this.secrets.delete(openRouterUserSecretId(uid, keyHash));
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
    };
}
