import { expect } from 'chai';
import * as fs from 'fs';
import * as path from 'path';

// ENC-954: canonical synced-collection registry, derived at module load
// from firestore.rules isAllowlistedEntityCollection (the shipped
// allowlist) instead of a hand-copied literal. The isolation sweep
// (userIsolation.rules.test.ts) iterates this list; completeness against
// the Kotlin sync surface and the Functions sync lists is asserted by
// syncCollectionCoverage.test.ts, which fails loudly naming any drifted
// collection until it is exercised by the sweep. Sources that must agree:
//   1. firestore.rules isAllowlistedEntityCollection (23 names) — derived.
//   2. Kotlin FirestoreSyncDependencyGraph GRAPH keys (23 names).
//   3. Kotlin FirestoreSyncCollectionOrder.reconciliationOrder (22 names;
//      search_tool_settings is synced via SearchToolSettingsSyncHandler and
//      the dependency graph but is not in the reconciliation/backfill order).
//   4. syncEventFeed.ts BACKFILL_COLLECTION_ORDER (22) and
//      SYNC_FEED_ALLOWLIST (22), same search_tool_settings exception.
export const REPO_ROOT = path.resolve(__dirname, '..', '..');

export function parseRulesAllowlist(rulesSource: string): string[] {
    const fnMatch = rulesSource.match(
        /function isAllowlistedEntityCollection\(collection\)\s*\{([\s\S]*?)\n {4}\}/,
    );
    expect(fnMatch, 'isAllowlistedEntityCollection not found in firestore.rules').to.not.equal(null);
    return Array.from(fnMatch![1].matchAll(/collection == '([^']+)'/g)).map((m) => m[1]);
}

export function parseKotlinReconciliationOrder(kotlinSource: string): string[] {
    const listMatch = kotlinSource.match(/listOf\(([\s\S]*?)\)/);
    expect(listMatch, 'Could not find listOf(...) in FirestoreSyncCollectionOrder.kt').to.not.equal(null);
    return Array.from(listMatch![1].matchAll(/"([^"]+)"/g)).map((m) => m[1]);
}

export function parseDependencyGraphCollections(kotlinSource: string): string[] {
    const graphStart = kotlinSource.indexOf('val GRAPH');
    const graphEnd = kotlinSource.indexOf('fun collectionPaths()', graphStart);
    expect(graphStart, 'GRAPH map not found in FirestoreSyncDependencyGraph.kt').to.be.greaterThan(-1);
    expect(graphEnd, 'collectionPaths() not found after GRAPH in FirestoreSyncDependencyGraph.kt').to.be.greaterThan(graphStart);
    const graphBlock = kotlinSource.slice(graphStart, graphEnd);
    return Array.from(graphBlock.matchAll(/"([^"]+)"\s+to\s+/g)).map((m) => m[1]);
}

export const ALLOWLISTED_SYNC_COLLECTIONS: readonly string[] = parseRulesAllowlist(
    fs.readFileSync(path.join(REPO_ROOT, 'firestore.rules'), 'utf8'),
);
