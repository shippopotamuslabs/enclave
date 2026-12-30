import { expect } from 'chai';
import 'mocha';
import {
    createInMemoryUsageLedgerRepository,
    UsageLedgerRepository,
} from './inference/usageLedger';
import {
    buildCleanupFailureSummary,
    cleanupFailureMessage,
    CleanupDeps,
    CleanupStorageFile,
    ORPHAN_GRACE_MS,
    runCleanupExpiredShares,
    shareMediaPrefix,
} from './scheduledCleanup';

interface MockStoredFile {
    name: string;
    timeCreated: string;
    deleted: boolean;
}

describe('cleanupExpiredShares & orphan sweep (ENC-348)', () => {
    function buildMockDeps(params: {
        docs: Array<{ id: string; expiresAt: number }>;
        files: MockStoredFile[];
        pageSize?: number;
        failMediaDeleteForShareIds?: string[];
        failOrphanDeleteForFileNames?: string[];
    }): {
        deps: CleanupDeps;
        deletedPrefixes: string[];
        deletedDocs: string[];
    } {
        const docsMap = new Map(params.docs.map((d) => [d.id, d]));
        const deletedPrefixes: string[] = [];
        const deletedDocs: string[] = [];
        const pageSize = params.pageSize ?? 100;

        const deps: CleanupDeps = {
            listExpiredShareIds: async (nowMs) =>
                Array.from(docsMap.values())
                    .filter((d) => d.expiresAt < nowMs)
                    .map((d) => d.id),
            deleteShareDoc: async (shareId) => {
                docsMap.delete(shareId);
                deletedDocs.push(shareId);
            },
            shareDocExists: async (shareId) => docsMap.has(shareId),
            deletePrefix: async (prefix) => {
                const failedShareId = params.failMediaDeleteForShareIds?.find(
                    (shareId) => prefix === shareMediaPrefix(shareId),
                );
                if (failedShareId !== undefined) {
                    throw new Error(`simulated media delete failure for ${failedShareId}`);
                }
                deletedPrefixes.push(prefix);
                for (const file of params.files) {
                    if (file.name.startsWith(prefix)) {
                        file.deleted = true;
                    }
                }
            },
            listMediaFilesPage: async (pageToken) => {
                const start = pageToken ? Number(pageToken) : 0;
                const slice = params.files.slice(start, start + pageSize);
                const nextToken =
                    start + pageSize < params.files.length ? String(start + pageSize) : undefined;
                const mapped: CleanupStorageFile[] = slice
                    .filter((f) => !f.deleted)
                    .map((file) => ({
                        name: file.name,
                        metadata: { timeCreated: file.timeCreated },
                        delete: async () => {
                            if (params.failOrphanDeleteForFileNames?.includes(file.name)) {
                                throw new Error(`simulated orphan delete failure for ${file.name}`);
                            }
                            file.deleted = true;
                        },
                    }));
                return { files: mapped, nextPageToken: nextToken };
            },
        };

        return { deps, deletedPrefixes, deletedDocs };
    }

    it('deletes expired shares and sweeps orphaned objects past grace period while keeping live and recent files', async () => {
        const nowMs = Date.parse('2026-12-05T15:00:00.000Z');
        const oldTimestamp = new Date(nowMs - ORPHAN_GRACE_MS - 60_000).toISOString();
        const freshTimestamp = new Date(nowMs - 5 * 60_000).toISOString();

        const files: MockStoredFile[] = [
            {
                name: 'shared_chat_media/expired-share/img1',
                timeCreated: oldTimestamp,
                deleted: false,
            },
            {
                name: 'shared_chat_media/active-share/img1',
                timeCreated: oldTimestamp,
                deleted: false,
            },
            {
                name: 'shared_chat_media/orphan-old/evil.html',
                timeCreated: oldTimestamp,
                deleted: false,
            },
            {
                name: 'shared_chat_media/orphan-old/evil2.bin',
                timeCreated: oldTimestamp,
                deleted: false,
            },
            {
                name: 'shared_chat_media/orphan-fresh/inflight.bin',
                timeCreated: freshTimestamp,
                deleted: false,
            },
            {
                name: 'shared_chat_media/malformed-orphan',
                timeCreated: oldTimestamp,
                deleted: false,
            },
        ];

        const { deps, deletedPrefixes, deletedDocs } = buildMockDeps({
            docs: [
                { id: 'expired-share', expiresAt: nowMs - 1_000 },
                { id: 'active-share', expiresAt: nowMs + 60_000 },
            ],
            files,
            pageSize: 2, // exercises pagination across multiple pages
        });

        const result = await runCleanupExpiredShares(deps, { nowMs });

        expect(result.expiredSharesDeleted).to.equal(1);
        expect(result.orphanedFilesDeleted).to.equal(3);
        expect(result.attemptedShares).to.equal(1);
        expect(result.failedShareIds).to.deep.equal([]);
        expect(result.failedOrphanFiles).to.deep.equal([]);
        expect(deletedPrefixes).to.deep.equal(['shared_chat_media/expired-share/']);
        expect(deletedDocs).to.deep.equal(['expired-share']);

        expect(files.find((f) => f.name.includes('expired-share'))?.deleted).to.equal(true);
        expect(files.find((f) => f.name.includes('active-share'))?.deleted).to.equal(false);
        expect(files.find((f) => f.name.includes('orphan-old/evil.html'))?.deleted).to.equal(true);
        expect(files.find((f) => f.name.includes('orphan-old/evil2.bin'))?.deleted).to.equal(true);
        expect(files.find((f) => f.name.includes('orphan-fresh'))?.deleted).to.equal(false);
        expect(files.find((f) => f.name.includes('malformed-orphan'))?.deleted).to.equal(true);
    });

    it('keeps the doc and processes other shares when a share media delete fails', async () => {
        const nowMs = Date.parse('2026-12-05T15:00:00.000Z');
        const oldTimestamp = new Date(nowMs - ORPHAN_GRACE_MS - 60_000).toISOString();

        const files: MockStoredFile[] = [
            {
                name: 'shared_chat_media/bad-share/img1',
                timeCreated: oldTimestamp,
                deleted: false,
            },
            {
                name: 'shared_chat_media/good-share/img1',
                timeCreated: oldTimestamp,
                deleted: false,
            },
        ];

        const { deps, deletedPrefixes, deletedDocs } = buildMockDeps({
            docs: [
                { id: 'bad-share', expiresAt: nowMs - 1_000 },
                { id: 'good-share', expiresAt: nowMs - 1_000 },
            ],
            files,
            failMediaDeleteForShareIds: ['bad-share'],
        });

        const result = await runCleanupExpiredShares(deps, { nowMs });

        expect(deletedDocs).to.deep.equal(['good-share']);
        expect(deletedPrefixes).to.deep.equal(['shared_chat_media/good-share/']);
        expect(files.find((f) => f.name.includes('bad-share'))?.deleted).to.equal(false);
        expect(files.find((f) => f.name.includes('good-share'))?.deleted).to.equal(true);
        expect(result).to.deep.contain({
            expiredSharesDeleted: 1,
            attemptedShares: 2,
        });
        expect(result.failedShareIds).to.deep.equal(['bad-share']);
        expect(result.failedOrphanFiles).to.deep.equal([]);

        const summary = buildCleanupFailureSummary(result);
        expect(summary).to.deep.equal({
            attempted: 2,
            succeeded: 1,
            failed: 1,
            failedShareIds: ['bad-share'],
            failedOrphanFiles: [],
        });
        expect(summary !== null && cleanupFailureMessage(summary)).to.equal(
            'Failed to delete media for 1 expired share(s): bad-share',
        );
    });

    it('reports the orphan file in its result when an orphaned file delete fails', async () => {
        const nowMs = Date.parse('2026-12-05T15:00:00.000Z');
        const oldTimestamp = new Date(nowMs - ORPHAN_GRACE_MS - 60_000).toISOString();
        const failedOrphan = 'shared_chat_media/orphan-bad/bad.bin';
        const succeededOrphan = 'shared_chat_media/orphan-good/good.bin';

        const files: MockStoredFile[] = [
            {
                name: 'shared_chat_media/expired-share/img1',
                timeCreated: oldTimestamp,
                deleted: false,
            },
            {
                name: failedOrphan,
                timeCreated: oldTimestamp,
                deleted: false,
            },
            {
                name: succeededOrphan,
                timeCreated: oldTimestamp,
                deleted: false,
            },
        ];

        const { deps, deletedDocs } = buildMockDeps({
            docs: [{ id: 'expired-share', expiresAt: nowMs - 1_000 }],
            files,
            failOrphanDeleteForFileNames: [failedOrphan],
        });

        const result = await runCleanupExpiredShares(deps, { nowMs });

        expect(result.failedOrphanFiles).to.deep.equal([failedOrphan]);
        expect(result.failedShareIds).to.deep.equal([]);
        expect(deletedDocs).to.deep.equal(['expired-share']);
        expect(files.find((f) => f.name.includes('expired-share'))?.deleted).to.equal(true);
        expect(files.find((f) => f.name === failedOrphan)?.deleted).to.equal(false);
        expect(files.find((f) => f.name === succeededOrphan)?.deleted).to.equal(true);

        const summary = buildCleanupFailureSummary(result);
        expect(summary).to.deep.equal({
            attempted: 1,
            succeeded: 1,
            failed: 0,
            failedShareIds: [],
            failedOrphanFiles: [failedOrphan],
        });
        expect(summary !== null && cleanupFailureMessage(summary)).to.equal(
            `Failed to delete 1 orphaned file(s): ${failedOrphan}`,
        );
    });

    it('resolves without a failure summary when all expired share media deletes succeed', async () => {
        const nowMs = Date.parse('2026-12-05T15:00:00.000Z');
        const oldTimestamp = new Date(nowMs - ORPHAN_GRACE_MS - 60_000).toISOString();

        const files: MockStoredFile[] = [
            {
                name: 'shared_chat_media/expired-share/img1',
                timeCreated: oldTimestamp,
                deleted: false,
            },
        ];

        const { deps, deletedDocs } = buildMockDeps({
            docs: [{ id: 'expired-share', expiresAt: nowMs - 1_000 }],
            files,
        });

        const result = await runCleanupExpiredShares(deps, { nowMs });

        expect(result.expiredSharesDeleted).to.equal(1);
        expect(result.failedShareIds).to.deep.equal([]);
        expect(result.failedOrphanFiles).to.deep.equal([]);
        expect(deletedDocs).to.deep.equal(['expired-share']);
        expect(buildCleanupFailureSummary(result)).to.equal(null);
        expect(result.reapedHolds).to.equal(0);
        expect(result.failedReapReservationIds).to.deep.equal([]);
    });

    it('ENC-1380: expired v2 doc deletes the media prefix sweep and the doc', async () => {
        const nowMs = Date.parse('2026-12-05T15:00:00.000Z');
        const oldTimestamp = new Date(nowMs - ORPHAN_GRACE_MS - 60_000).toISOString();
        const files: MockStoredFile[] = [
            {
                name: 'shared_chat_media/expired-v2/m1',
                timeCreated: oldTimestamp,
                deleted: false,
            },
            {
                name: 'shared_chat_media/expired-v2/legacy1',
                timeCreated: oldTimestamp,
                deleted: false,
            },
        ];
        const { deps, deletedPrefixes, deletedDocs } = buildMockDeps({
            docs: [{ id: 'expired-v2', expiresAt: nowMs - 1_000 }],
            files,
        });
        const result = await runCleanupExpiredShares(deps, { nowMs });

        expect(files.every((f) => f.deleted)).to.equal(true);
        expect(deletedPrefixes).to.deep.equal(['shared_chat_media/expired-v2/']);
        expect(deletedDocs).to.deep.equal(['expired-v2']);
        expect(result.expiredSharesDeleted).to.equal(1);
        expect(result.failedShareIds).to.deep.equal([]);
    });
});

describe('expired usage hold reaper (ENC-741)', () => {
    const PERIOD = {
        periodKey: 'm_2026-12',
        allowanceMicroUsd: 1_000_000,
        periodEndMillis: Date.UTC(2027, 0, 1),
    };

    function shareOnlyDeps(): { deps: CleanupDeps } {
        const deps: CleanupDeps = {
            listExpiredShareIds: async () => [],
            deleteShareDoc: async () => undefined,
            shareDocExists: async () => false,
            deletePrefix: async () => undefined,
            listMediaFilesPage: async () => ({ files: [] }),
        };
        return { deps };
    }

    function wireReaper(deps: CleanupDeps, repo: UsageLedgerRepository, nowMs: number): void {
        deps.listExpiredUsageHolds = (at, limit) => repo.listExpiredHolds(at, limit);
        deps.settleExpiredUsageHold = async (ref) => {
            await repo.settle({
                uid: ref.uid,
                periodKey: ref.periodKey,
                reservationId: ref.reservationId,
                outcome: 'aborted',
                nowMs,
            });
        };
    }

    it('converts an expired hold to an aborted entry and moves reserved to settled; unexpired untouched', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        await repo.reserve({
            uid: 'alice',
            period: PERIOD,
            kind: 'tokens',
            model: 'openai/gpt-5',
            estimatedMicroUsd: 500,
            nowMs: 1_000,
            holdTtlMs: 100,
            reservationId: 'expired-1',
        });
        await repo.reserve({
            uid: 'alice',
            period: PERIOD,
            kind: 'tokens',
            model: 'openai/gpt-5',
            estimatedMicroUsd: 700,
            nowMs: 1_000,
            holdTtlMs: 100_000,
            reservationId: 'fresh-1',
        });
        const { deps } = shareOnlyDeps();
        const nowMs = 5_000;
        wireReaper(deps, repo, nowMs);

        const result = await runCleanupExpiredShares(deps, { nowMs });

        expect(result.reapedHolds).to.equal(1);
        expect(result.failedReapReservationIds).to.deep.equal([]);
        const entry = await repo.getEntry('alice', 'm_2026-12', 'expired-1');
        expect(entry?.status).to.equal('aborted');
        expect(entry?.costMicroUsd).to.equal(500);
        expect(entry?.reservedMicroUsd).to.equal(500);
        expect(await repo.getHold('alice', 'm_2026-12', 'expired-1')).to.equal(undefined);
        expect(await repo.getHold('alice', 'm_2026-12', 'fresh-1')).to.not.equal(undefined);
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.settledTokensMicroUsd).to.equal(500);
        expect(summary?.reservedTokensMicroUsd).to.equal(700);
    });

    it('racing settle already done: reaper no-ops on the captured ref', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        await repo.reserve({
            uid: 'alice',
            period: PERIOD,
            kind: 'compute',
            estimatedMicroUsd: 500,
            nowMs: 1_000,
            holdTtlMs: 100,
            reservationId: 'raced-1',
        });
        const nowMs = 5_000;
        const captured = await repo.listExpiredHolds(nowMs, 100);
        expect(captured).to.have.lengthOf(1);
        await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'raced-1',
            actualMicroUsd: 111,
            outcome: 'completed',
            nowMs: 4_000,
        });

        const { deps } = shareOnlyDeps();
        deps.listExpiredUsageHolds = async () => captured;
        deps.settleExpiredUsageHold = async (ref) => {
            await repo.settle({
                uid: ref.uid,
                periodKey: ref.periodKey,
                reservationId: ref.reservationId,
                outcome: 'aborted',
                nowMs,
            });
        };

        const result = await runCleanupExpiredShares(deps, { nowMs });

        expect(result.failedReapReservationIds).to.deep.equal([]);
        const entry = await repo.getEntry('alice', 'm_2026-12', 'raced-1');
        expect(entry?.status).to.equal('completed');
        expect(entry?.costMicroUsd).to.equal(111);
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.settledComputeMicroUsd).to.equal(111);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });
});
