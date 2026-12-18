import { logger } from 'firebase-functions';
import { KeyProvisioningRepository } from './keyProvisioning';
import { UserKeySecretStore } from './userKeyStore';

export interface ResolvedUpstreamKey {
    rawKey: string;
    fromCache: boolean;
}

export interface UpstreamKeyOptions {
    forceRefresh?: boolean;
}

export type UpstreamKeyResolver = (
    uid: string,
    options?: UpstreamKeyOptions,
) => Promise<ResolvedUpstreamKey>;

export class KeyNotProvisionedError extends Error {
    readonly code = 'key_not_provisioned' as const;

    constructor() {
        super('Inference key not provisioned.');
        this.name = 'KeyNotProvisionedError';
    }
}

/**
 * Default per-user key resolver: metadata is read on every call (revoke and
 * rotation propagate immediately); only the Secret Manager fetch is skipped
 * while the instance-memory cache still matches the metadata keyHash.
 * `forceRefresh` evicts that cache entry and re-reads the secret.
 */
export function createDefaultUpstreamKeyResolver(deps: {
    repo: KeyProvisioningRepository;
    secretStore: UserKeySecretStore;
}): UpstreamKeyResolver {
    const cache = new Map<string, { keyHash: string; rawKey: string }>();
    return async (uid, options) => {
        const metadata = await deps.repo.get(uid);
        if (!metadata || metadata.status !== 'active') {
            throw new KeyNotProvisionedError();
        }
        const cached = cache.get(uid);
        if (!options?.forceRefresh && cached && cached.keyHash === metadata.keyHash) {
            return { rawKey: cached.rawKey, fromCache: true };
        }
        const rawKey = await deps.secretStore.get(uid, metadata.keyHash);
        if (rawKey === undefined) {
            cache.delete(uid);
            logger.warn('inference proxy: provisioned key secret missing', { uid });
            throw new Error('Upstream key unavailable.');
        }
        cache.set(uid, { keyHash: metadata.keyHash, rawKey });
        return { rawKey, fromCache: false };
    };
}
