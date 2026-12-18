import { SecretManagerServiceClient } from '@google-cloud/secret-manager';

/**
 * ENC-980: per-user OpenRouter key storage. One GCP Secret Manager secret per
 * user (id `openrouter-key-<uid>`) holds the raw minted key; raw keys never
 * reach Firestore, logs, or responses.
 */

export function openRouterUserSecretId(uid: string): string {
    return `openrouter-key-${uid}`;
}

export interface UserKeySecretStore {
    get(uid: string): Promise<string | undefined>;
    put(uid: string, rawKey: string): Promise<void>;
    delete(uid: string): Promise<void>;
}

export class InMemoryUserKeySecretStore implements UserKeySecretStore {
    private readonly secrets = new Map<string, string>();

    async get(uid: string): Promise<string | undefined> {
        return this.secrets.get(uid);
    }

    async put(uid: string, rawKey: string): Promise<void> {
        this.secrets.set(uid, rawKey);
    }

    async delete(uid: string): Promise<void> {
        this.secrets.delete(uid);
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
    const secretName = (uid: string): string => `${parent}/secrets/${openRouterUserSecretId(uid)}`;

    return {
        async get(uid) {
            try {
                const [response] = await client.accessSecretVersion({
                    name: `${secretName(uid)}/versions/latest`,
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
        async put(uid, rawKey) {
            const name = secretName(uid);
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
                    secretId: openRouterUserSecretId(uid),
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
        async delete(uid) {
            try {
                await client.deleteSecret({ name: secretName(uid) });
            } catch (error) {
                if (grpcCode(error) !== GRPC_NOT_FOUND) {
                    throw error;
                }
            }
        },
    };
}
