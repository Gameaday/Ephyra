# Source Legacy Removal Plan

> **Task:** `SRC-000C`
> **Status:** planning artifact; removal is not yet authorized.

## Removal principles

- Do not delete a working path before its replacement passes the same product scenario.
- Do not preserve legacy behavior merely because it is tested.
- Do not let a compatibility adapter become a dependency of a new feature.
- Every removal step must have a replacement, evidence, and rollback boundary.
- Every removal step must answer, in the step itself: **what fact or capability did this component own, and who owns it now?** "Nobody, and nothing read it" is the only answer that authorises deletion without a replacement. An adapter is never a reason to keep dead code and never the owner of a fact — see [ADR-0012](../adr/0012-source-existence-and-identity-have-one-owner.md).

## Removal sequence

### R-001 — Freeze new legacy dependencies (complete)

- Add architecture checks for new feature imports of `eu.kanade.tachiyomi.source.*`.
- New source code must use target contracts.
- Existing legacy imports become an explicit allowlist.

`SourceApiBoundaryTest` enforces this for the target source API. The current allowlist is limited to the existing compatibility ABI/adapter files; it is not permission for new target code to use legacy types.

### R-002 — Introduce the target gateway (complete)

- Add `SourceDescriptor`.
- Add capability declarations.
- Add typed operation outcomes.
- Add `SourceGateway`.
- Add capability contract tests.

### R-003 — Introduce local and native sources

- Implement local source adapter.
- Implement one controlled native HTTP source adapter.
- Prove search, details, units, resources, health, offline behavior, and cancellation.

### R-004 — Replace global search execution (in progress)

- Introduce `GlobalSearchCoordinator` as the target product seam over `NativeSourceRegistry` and `SearchSession`.
- Introduce `TargetSearchMapper` as a pure, source-neutral product presentation boundary.
- Introduce `TargetSearchCommand` for explicit open-details, persist, and add-to-library actions.
- Define `DurableSeriesIdentity` and `SeriesRepository` before changing Room. **Complete as a pure contract**; follow `../TARGET_DATA_SCHEMA.md` for the target schema.
- `DATA-001A`: implement target Room entity/DAO contracts and migration fixtures in an isolated boundary; do not mutate `@Database(version = 3)` yet. **Complete as an isolated contract.**
- `DATA-001B`: define and test reversible legacy-to-target mapping plans. **Complete as a pure mapper**; Room and backup execution remain open.
- `DATA-001D`: implement an isolated target Room database, transaction writer, repository, and migration fixture. **Complete and tested**; source-owned metadata may refresh on rerun, while library membership, read/bookmark/progress state, and history are preserved. The live Room v3 database remains unchanged. The current repository intentionally does not merge cross-source series; that requires explicit canonical-linking policy.
- `DATA-001F`: define canonical cross-source identity/link policy. **Complete and tested**; candidate evidence, confidence, explicit confirmation, rejection, and revocation are auditable and reversible. No title-only or automatic linking is permitted.
- `DATA-001G`: implement the isolated target link repository and Room execution contract. **Complete and tested**; proposals require durable canonical and linked source representations, are idempotent, preserve evidence/content types, and transition only through the domain lifecycle.
- `DATA-001H`: target repository production cutover decision. **Complete as a decision gate; production cutover deferred** until target schema parity, production backup/restore, migration rehearsal, rollback, and device evidence are complete. See `../TARGET_DATA_CUTOVER.md`.
- `DATA-001I`: production parity matrix and migration rehearsal fixture. **In progress**; category, source-neutral tracking, excluded-scanlator policy, target backup, confirmed-link aggregate projection, isolated migration rehearsal, source lifecycle persistence, and descriptor reconciliation are covered. Reconciliation uses real native descriptors, preserves user install/enabled state, rejects stale or inconsistent revisions, and reports missing entries without auto-uninstalling them. Lifecycle rows are not fabricated from legacy numeric source rows; credentials/permission grants remain outside Room and backup. The [download artifact contract](../DOWNLOAD_ARTIFACT_CONTRACT.md) defines filesystem authority and queue separation, but the verifier/reconciled index remain unimplemented. Production source startup wiring, production tracker scheduling/adapters, production backup bridge, source selection/navigation, and production cutover rehearsal remain open. See `../TARGET_DATA_PARITY.md`.
- Move fan-out, deadlines, partial results, and cancellation out of `SearchViewModel` in a later product seam.
- Move deduplication and ranking into pure domain code.
- Remove search-time persistence.

`SearchSession`, `NativeSourceRegistry`, `GlobalSearchCoordinator`, and `TargetSearchMapper` are implemented and tested. `GlobalSearchViewModel` remains on the legacy execution path until an explicit `SourceContentItem` to product-library/series presentation mapping is approved. R-008 is not authorized yet. **B6 (2026-11-08) makes this the recorded resting state for the whole cluster**, not a temporary one: the mapping approval, R-008's native-coverage precondition, and — for any persist handler — the `DATA-001H` rollback boundary are the named review conditions before the ViewModel migration or the `TargetSearchCommand` handlers can execute (see the `REBUILD_STATUS.md` B6 change-log row).

### R-005 — Replace browse and updates surfaces

- Move browse to capability-gated catalog queries.
- Move updates to a capability-gated updates gateway.
- Keep source-specific filters in adapter-owned query models.
- Remove `FilterList` from target feature contracts.

### R-006 — Add external source lifecycle

- Establish the single registration and identity owner **before** extending lifecycle work: source existence and source identity are read from one registry, and a health observation may degrade or quarantine a source but never erase its definition (`SRC-011`, [ADR-0012](../adr/0012-source-existence-and-identity-have-one-owner.md)).
- Define external source package format.
- Add source revision and trust metadata.
- Add install/update/remove lifecycle.
- Add sandbox and permission contract.
- Preserve source identity across updates.

### R-007 — Add authenticated sources and Jellyfin

- Add authentication capability.
- Add credential store integration.
- Add `ContentCollection`.
- Add Jellyfin source adapter.
- Keep Jellyfin progress sync separate from content retrieval.

### R-008 — Remove legacy bridge

Preconditions:

- zero-legacy startup and core product scenarios pass;
- native/local sources cover required product capabilities;
- search, browse, updates, migration, and reader no longer import legacy types;
- source installation/trust has independent lifecycle;
- backup/restore and clean install are verified;
- user-facing compatibility is documented.

Delete:

- ~~`ContentSourceAdapter`~~ — **done 2026-09-30.** The "after all callers are migrated" condition was never going to be met, because it had no callers to migrate: one implementor of `ContentCatalogueSource`, zero consumers of it, and `SOURCE_DISCOVERY_EXECUTION.md` already recorded that the native path does not use it. A removal plan entry with no callers behind it is a queue item that can never be worked, which is worse than no entry at all.
- `LegacySourceGateway`;
- `DynamicHttpSource`;
- `SourceManager` compatibility interface;
- legacy `SourceRepository` search methods;
- direct `FilterList` usage;
- `SManga`/`SChapter`/legacy `Page` usage outside compatibility;
- extension service-locator support;
- obsolete source fallback and heuristic-as-authority paths.

## Rollback boundary

Until R-008 is complete, legacy paths remain available. They are not allowed to be used by new target features. A release may temporarily ship with both paths only when the compatibility path is isolated, measured, and covered by a removal date/task.

## Related documents

- [Compatibility matrix](SOURCE_COMPATIBILITY_MATRIX.md)
- [Inventory](SOURCE_INVENTORY.md)
- [Source discovery architecture](../SOURCE_DISCOVERY_ARCHITECTURE.md)
