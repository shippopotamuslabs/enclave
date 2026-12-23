import { expect } from 'chai';
import * as fs from 'fs';
import 'mocha';
import * as path from 'path';
import { BACKFILL_COLLECTION_ORDER, SYNC_FEED_ALLOWLIST } from './syncEventFeed';
import {
    ALLOWLISTED_SYNC_COLLECTIONS,
    REPO_ROOT,
    parseDependencyGraphCollections,
    parseKotlinReconciliationOrder,
} from './syncCollectionRegistry';

// Coverage completeness (ENC-954): every synced collection named by any
// source must have cross-user isolation cases in the emulator sweep
// (userIsolation.rules.test.ts), which iterates ALLOWLISTED_SYNC_COLLECTIONS
// derived from firestore.rules in syncCollectionRegistry.ts. These checks
// live in the plain `npm test` suite (no emulator) so collection drift
// fails fast, naming the offending collection, before any emulator run.
// Adding a synced collection in Kotlin, the Functions backfill, or
// firestore.rules fails here until the sweep exercises it: for the rules
// allowlist that is automatic (the registry is parsed from the rules);
// for the Kotlin/Functions lists the equality pins below force review.
describe('sync collection coverage registry (ENC-954)', () => {
    const firestoreDir = path.join(
        REPO_ROOT,
        'core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/remote/firestore',
    );

    function sorted(values: Iterable<string>): string[] {
        return [...values].sort();
    }

    function difference(a: Iterable<string>, b: ReadonlySet<string>): string[] {
        return [...a].filter((value) => !b.has(value));
    }

    it('registry has no duplicates and matches Kotlin FirestoreSyncDependencyGraph GRAPH keys', () => {
        expect(new Set(ALLOWLISTED_SYNC_COLLECTIONS).size).to.equal(ALLOWLISTED_SYNC_COLLECTIONS.length);
        const graphCollections = parseDependencyGraphCollections(
            fs.readFileSync(path.join(firestoreDir, 'FirestoreSyncDependencyGraph.kt'), 'utf8'),
        );
        expect(
            sorted(ALLOWLISTED_SYNC_COLLECTIONS),
            'ALLOWLISTED_SYNC_COLLECTIONS (parsed from firestore.rules) drifted from FirestoreSyncDependencyGraph.kt GRAPH keys; ' +
                'keep the rules allowlist and the Kotlin sync surface in step and exercise the new collection in the sweep',
        ).to.deep.equal(sorted(graphCollections));
    });

    it('every Kotlin reconciliationOrder collection is covered (search_tool_settings is the one pinned exception)', () => {
        const kotlinOrder = parseKotlinReconciliationOrder(
            fs.readFileSync(path.join(firestoreDir, 'FirestoreSyncCollectionOrder.kt'), 'utf8'),
        );
        const registry = new Set(ALLOWLISTED_SYNC_COLLECTIONS);
        expect(
            difference(kotlinOrder, registry),
            'FirestoreSyncCollectionOrder.reconciliationOrder contains collections missing from ALLOWLISTED_SYNC_COLLECTIONS; add isolation coverage',
        ).to.deep.equal([]);
        // search_tool_settings syncs via its handler + dependency graph but
        // is deliberately absent from the reconciliation/backfill order.
        // If that changes, this pin must be revisited consciously.
        expect(difference(ALLOWLISTED_SYNC_COLLECTIONS, new Set(kotlinOrder))).to.deep.equal([
            'search_tool_settings',
        ]);
    });

    it('Functions backfill order matches Kotlin reconciliation order exactly, and sync-feed allowlist stays within the covered registry', () => {
        const registry = new Set(ALLOWLISTED_SYNC_COLLECTIONS);
        const kotlinOrder = parseKotlinReconciliationOrder(
            fs.readFileSync(path.join(firestoreDir, 'FirestoreSyncCollectionOrder.kt'), 'utf8'),
        );
        // Exact sequence, not a sorted set: backfill order is load-bearing
        // (parents always precede children during reconciliation).
        expect(BACKFILL_COLLECTION_ORDER).to.deep.equal(kotlinOrder);
        expect(difference(SYNC_FEED_ALLOWLIST, registry)).to.deep.equal([]);
        expect(difference(ALLOWLISTED_SYNC_COLLECTIONS, new Set(SYNC_FEED_ALLOWLIST))).to.deep.equal([
            'search_tool_settings',
        ]);
    });
});
