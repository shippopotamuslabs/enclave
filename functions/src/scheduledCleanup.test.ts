import { expect } from 'chai';
import 'mocha';
import {
    CleanupDeps,
    CleanupStorageFile,
    ORPHAN_GRACE_MS,
    runCleanupExpiredShares,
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
                const shareId = prefix.slice('shared_chat_media/'.length, -1);
                if (params.failMediaDeleteForShareIds?.includes(shareId)) {
                    throw new Error(`simulated media delete failure for ${shareId}`);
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
        expect(deletedPrefixes).to.deep.equal(['shared_chat_media/expired-share/']);
        expect(deletedDocs).to.deep.equal(['expired-share']);

        expect(files.find((f) => f.name.includes('expired-share'))?.deleted).to.equal(true);
        expect(files.find((f) => f.name.includes('active-share'))?.deleted).to.equal(false);
        expect(files.find((f) => f.name.includes('orphan-old/evil.html'))?.deleted).to.equal(true);
        expect(files.find((f) => f.name.includes('orphan-old/evil2.bin'))?.deleted).to.equal(true);
        expect(files.find((f) => f.name.includes('orphan-fresh'))?.deleted).to.equal(false);
        expect(files.find((f) => f.name.includes('malformed-orphan'))?.deleted).to.equal(true);
    });

    function captureConsoleError(): { messages: string[]; restore: () => void } {
        const original = console.error;
        const messages: string[] = [];
        console.error = (...args: unknown[]) => {
            messages.push(args.map((arg) => String(arg)).join(' '));
        };
        return {
            messages,
            restore: () => {
                console.error = original;
            },
        };
    }

    function parseSummaries(messages: string[]): Array<Record<string, unknown>> {
        return messages
            .filter((m) => m.includes('scheduledCleanup expired shares summary'))
            .map((m) => JSON.parse(m.slice(m.indexOf('{'))) as Record<string, unknown>);
    }

    it('keeps the doc, processes other shares, and fails the run when a share media delete fails', async () => {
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

        const captured = captureConsoleError();
        let caught: unknown;
        try {
            await runCleanupExpiredShares(deps, { nowMs });
        } catch (e) {
            caught = e;
        } finally {
            captured.restore();
        }

        expect(caught).to.be.instanceOf(Error);
        expect(deletedDocs).to.deep.equal(['good-share']);
        expect(deletedPrefixes).to.deep.equal(['shared_chat_media/good-share/']);
        expect(files.find((f) => f.name.includes('bad-share'))?.deleted).to.equal(false);
        expect(files.find((f) => f.name.includes('good-share'))?.deleted).to.equal(true);

        const summaries = parseSummaries(captured.messages);
        expect(summaries).to.have.lengthOf(1);
        expect(summaries[0]).to.deep.equal({
            attempted: 2,
            succeeded: 1,
            failed: 1,
            failedShareIds: ['bad-share'],
            failedOrphanFiles: [],
        });
    });

    it('fails the run and reports the orphan file when an orphaned file delete fails', async () => {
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

        const captured = captureConsoleError();
        let caught: unknown;
        try {
            await runCleanupExpiredShares(deps, { nowMs });
        } catch (e) {
            caught = e;
        } finally {
            captured.restore();
        }

        expect(caught).to.be.instanceOf(Error);
        expect((caught as Error).message).to.include(failedOrphan);
        expect(deletedDocs).to.deep.equal(['expired-share']);
        expect(files.find((f) => f.name.includes('expired-share'))?.deleted).to.equal(true);
        expect(files.find((f) => f.name === failedOrphan)?.deleted).to.equal(false);
        expect(files.find((f) => f.name === succeededOrphan)?.deleted).to.equal(true);

        const summaries = parseSummaries(captured.messages);
        expect(summaries).to.have.lengthOf(1);
        expect(summaries[0]).to.deep.equal({
            attempted: 1,
            succeeded: 1,
            failed: 0,
            failedShareIds: [],
            failedOrphanFiles: [failedOrphan],
        });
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

        const captured = captureConsoleError();
        let result;
        try {
            result = await runCleanupExpiredShares(deps, { nowMs });
        } finally {
            captured.restore();
        }

        expect(result.expiredSharesDeleted).to.equal(1);
        expect(deletedDocs).to.deep.equal(['expired-share']);
        expect(parseSummaries(captured.messages)).to.have.lengthOf(0);
    });
});
