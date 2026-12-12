# DATA_LAYER_RULES.md

Scope: `:core:infrastructure:data` — Room, entities/DAOs, repositories,
mapping, Firebase/network persistence, WorkManager. Enforce with
`ARCHITECTURE_RULES.md`; port ownership canon is
`contracts/gospel/android/architecture.md`.

## Schema truth

The exported Room schema is the only schema reference. `@Database` version and
entity list live in `EnclaveDatabase.kt`; generated JSON lives under
`core/infrastructure/data/schemas/com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase/`
(`room.schemaLocation` in the data module's build file). Read the JSON matching
the current version — never copy illustrative tables into code or docs, and
never infer tables from older schema files in that directory.

**Schema lock:** schema changes need explicit developer authorization. Never
add tables/columns for transient UI state (`is_typing`, `is_loading`) —
that state belongs in the UI layer.

## Invariants

- Entities live only in `:core:infrastructure:data`; never expose Room types
  or annotations to `:app`, features, domain, or UI. One `@Entity` per table
  with explicit `tableName`; UUID string PKs for sync-ready data; fields
  non-null unless genuinely optional; timestamps are `Long` epoch millis
  (formatting happens above the data layer). Prefer normalized tables over
  `@TypeConverter`. CRDT/sync columns carry logical/vector clocks — never
  rely on server timestamps alone for conflict resolution.
- DAOs: one per entity/group; `Flow<List<Entity>>` for observable queries,
  `suspend` for one-shot writes; entities only out of DAOs (never domain
  models). Prefer explicit `@Query` SQL when conflict behavior matters.
  Multi-table writes use `@Transaction`.
- Mapping boundaries: entity ↔ domain mapping is pure functions inside this
  module only; domain → presentation mapping happens in ViewModels.
  Infrastructure classes implement application `*Port` interfaces
  (`*Repository` survives only as an implementation-class name).
- Threading: Room calls are `suspend`/`Flow` — Room owns its dispatcher; do
  not wrap DAO calls in `withContext(Dispatchers.IO)`. Heavy file/hash/bulk
  work does use `Dispatchers.IO` in the repository.

## Verification

`./gradlew :core:infrastructure:data:kspDebugKotlin` (Room compiles in the
data module — the app module's KSP is empty for Room) plus
`:core:infrastructure:data:assembleDebug`. Any schema/migration change must
ship migration tests (`EnclaveDatabaseMigrationTest` is the precedent) and
the regenerated exported schema JSON in the same change.