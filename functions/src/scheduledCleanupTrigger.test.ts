import { expect } from 'chai';
import 'mocha';
import { CLEANUP_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import { CleanupDeps } from './scheduledCleanup';
import {
    cleanupExpiredShares,
    cleanupExpiredSharesOptions,
    runScheduledCleanupExpiredShares,
} from './scheduledCleanupTrigger';

function buildDeps(overrides: Partial<CleanupDeps> = {}): CleanupDeps {
    return {
        listExpiredShareIds: async () => [],
        deleteShareDoc: async () => undefined,
        shareDocExists: async () => false,
        deletePrefix: async () => undefined,
        listMediaFilesPage: async () => ({ files: [] }),
        ...overrides,
    };
}

describe('cleanupExpiredShares wrapper (Gen 2, ENC-1036 slice 8)', () => {
    it('pins the cleanup service account, schedule, and region in the options', () => {
        expect(CLEANUP_FUNCTIONS_SERVICE_ACCOUNT).to.equal(
            'enclave-cleanup@enclave-497101.iam.gserviceaccount.com',
        );
        expect(cleanupExpiredSharesOptions.serviceAccount).to.equal(
            CLEANUP_FUNCTIONS_SERVICE_ACCOUNT,
        );
        expect(cleanupExpiredSharesOptions.schedule).to.equal('every 60 minutes');
        expect(cleanupExpiredSharesOptions.region).to.equal('us-central1');
        expect(cleanupExpiredShares).to.be.a('function');
    });

    it('completes without throwing when the sweep has no failures', async () => {
        await runScheduledCleanupExpiredShares(buildDeps());
    });

    it('throws on partial failure (failed share media delete)', async () => {
        const deps = buildDeps({
            listExpiredShareIds: async () => ['share-1'],
            deletePrefix: async () => {
                throw new Error('simulated media delete failure');
            },
        });
        let thrown: unknown;
        try {
            await runScheduledCleanupExpiredShares(deps);
        } catch (e) {
            thrown = e;
        }
        expect(thrown).to.be.instanceOf(Error);
        expect((thrown as Error).message).to.contain('share-1');
    });
});
