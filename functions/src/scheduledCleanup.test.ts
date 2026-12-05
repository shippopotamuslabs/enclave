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
});
