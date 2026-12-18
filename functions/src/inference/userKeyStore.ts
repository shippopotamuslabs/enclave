import { SecretManagerServiceClient } from '@google-cloud/secret-manager';
import { logger } from 'firebase-functions';
import { INFERENCE_PROXY_SERVICE_ACCOUNT } from './inferenceProxyContract';

export { INFERENCE_PROXY_SERVICE_ACCOUNT };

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

/**
 * ENC-1038: the inference proxy reads per-user secrets under its own
 * service account. It used to hold project-wide
 * `roles/secretmanager.secretAccessor`, which also covered every static
 * secret in the project. Per-user secrets instead carry a per-secret
 * accessor binding for exactly this account (defined once in
 * inferenceProxyContract.ts), so the project-wide grant can be dropped.
 */
export const SECRET_ACCESSOR_ROLE = 'roles/secretmanager.secretAccessor';
export const INFERENCE_PROXY_ACCESSOR_MEMBER = `serviceAccount:${INFERENCE_PROXY_SERVICE_ACCOUNT}`;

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
    /** ENC-1038: idempotently attach the proxy accessor binding to an existing secret. */
    ensureProxyBinding(uid: string, keyHash: string): Promise<void>;
}

export class InMemoryUserKeySecretStore implements UserKeySecretStore {
    private readonly secrets = new Map<string, string>();
    private readonly createTimes = new Map<string, number>();
    /** Secret ids ensureProxyBinding was called for, in call order. */
    readonly ensuredProxyBindings: string[] = [];

    async ensureProxyBinding(uid: string, keyHash: string): Promise<void> {
        this.ensuredProxyBindings.push(openRouterUserSecretId(uid, keyHash));
    }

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
const GRPC_ABORTED = 10;

export interface SecretIamBinding {
    role?: string | null;
    members?: string[] | null;
}

export interface SecretIamPolicy {
    bindings?: SecretIamBinding[] | null;
    etag?: string | Uint8Array | null;
    version?: number | null;
}

export function createSecretManagerUserKeyStore(deps: {
    projectId: string;
    client?: SecretManagerServiceClient;
}): UserKeySecretStore {
    const client = deps.client ?? new SecretManagerServiceClient();
    const parent = `projects/${deps.projectId}`;
    const secretName = (uid: string, keyHash: string): string =>
        `${parent}/secrets/${openRouterUserSecretId(uid, keyHash)}`;

    /**
     * ENC-1038: merges the proxy's accessor binding into the secret's
     * existing IAM policy (getIamPolicy -> merge -> setIamPolicy) so
     * bindings already on the secret are never clobbered. No setIamPolicy
     * call when the binding is already present. An ABORTED reply means a
     * concurrent writer changed the policy between the get and the set
     * (etag mismatch): re-fetch and re-merge, up to 3 attempts.
     */
    const ensureProxyAccessorBinding = async (name: string): Promise<void> => {
        for (let attempt = 0; ; attempt += 1) {
            try {
                const [policy] = await client.getIamPolicy({ resource: name });
                const existing: SecretIamPolicy = policy ?? {};
                const bindings: SecretIamBinding[] = (existing.bindings ?? []).map((binding) => ({
                    ...binding,
                    members: [...(binding.members ?? [])],
                }));
                const accessor = bindings.find(
                    (binding) => binding.role === SECRET_ACCESSOR_ROLE,
                );
                if (accessor) {
                    if ((accessor.members ?? []).includes(INFERENCE_PROXY_ACCESSOR_MEMBER)) {
                        return;
                    }
                    accessor.members = [
                        ...(accessor.members ?? []),
                        INFERENCE_PROXY_ACCESSOR_MEMBER,
                    ];
                } else {
                    bindings.push({
                        role: SECRET_ACCESSOR_ROLE,
                        members: [INFERENCE_PROXY_ACCESSOR_MEMBER],
                    });
                }
                await client.setIamPolicy({
                    resource: name,
                    policy: { ...existing, bindings },
                });
                return;
            } catch (error) {
                if (grpcCode(error) !== GRPC_ABORTED || attempt >= 2) {
                    throw error;
                }
            }
        }
    };

    const addVersion = async (name: string, rawKey: string): Promise<void> => {
        await client.addSecretVersion({
            parent: name,
            payload: { data: Buffer.from(rawKey, 'utf8') },
        });
    };

    /**
     * Creates the secret (tolerating a lost create race) and ensures its
     * proxy binding before any version exists. Fail-closed: a binding
     * error propagates and the secret is left EMPTY — never deleted,
     * because Secret Manager deletion is a soft delete that reserves the
     * id for 30 days. A retry reaches the secret through the existing
     * path below and re-ensures the binding before adding its version.
     */
    const createSecretWithBinding = async (
        name: string,
        uid: string,
        keyHash: string,
    ): Promise<void> => {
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
            // Lost a create race: fall through and ensure the binding here
            // too, before this call adds any version.
        }
        await ensureProxyAccessorBinding(name);
    };

    /** True when the secret exists (binding ensured); false on NOT_FOUND. */
    const ensureBindingForExistingSecret = async (name: string): Promise<boolean> => {
        try {
            await ensureProxyAccessorBinding(name);
            return true;
        } catch (error) {
            if (grpcCode(error) === GRPC_NOT_FOUND) {
                return false;
            }
            throw error;
        }
    };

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
            // ENC-1038: the proxy binding is ensured BEFORE any version is
            // added, on every path — a secret that already exists (rotation,
            // retry of a failed provisioning, or one created before this
            // binding existed) is checked and healed in place, not just
            // secrets this call creates. ensureProxyAccessorBinding only
            // calls setIamPolicy when the binding is actually missing, so
            // the steady-state cost is one getIamPolicy per put. If the
            // binding cannot be ensured the put fails before the version
            // lands: no key is ever live without its binding.
            if (!(await ensureBindingForExistingSecret(name))) {
                await createSecretWithBinding(name, uid, keyHash);
            }
            await addVersion(name, rawKey);
        },
        async ensureProxyBinding(uid, keyHash) {
            await ensureProxyAccessorBinding(secretName(uid, keyHash));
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
