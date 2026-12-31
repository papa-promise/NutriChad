# Mapping: existing NutriChad diary storage ↔ `nutrichad.diary-day`

Inspected upstream at `papa-promise/NutriChad` `main` commit `9e5cac2` (tag `v0.4.28-alpha.37`, 2026-12-31). Relevant sources: `app/src/main/java/app/nutrichad/Store.kt`, `Diary.kt`, `Offline.kt`, `AiRange.kt`, `CompactAiCopy.kt`, `Reports.kt`, `Transfer.kt`, `Sync.kt`, `Providers.kt`, `PortionUnits.kt`, `ADR.md`, `AI_COPY_FORMAT.md`, `FATSECRET_NUTRIENTS.md`.

## 1. Storage model overview

- Room tables: `Media`, `Card` (`body` = JSON `Product`), `GroupRow` (`body` = JSON `Batch`), `Line` (`body` = JSON `Entry`, FK to `GroupRow`/`Card`), `Preference` (id 1 settings, id 2 journal, id 3 per-day revisions map, id 4 pending nutrition edits).
- `Batch`: `id`, `diaryDay`, `eatenAtMs`, `zone`, `offsetSeconds`, `iso`, `createdAtMs`, `updatedAtMs`.
- `Entry`: `id`, `batchId`, `position`, `item`, `editedIso?`, `modifiedMs?`, `originalBatch?`, `originalPosition?`.
- `Item`: `snapshot: Product`, `portion: Portion`, `meal: Int?` (0..3), `caffeineMg: Long?`.
- `Product`: `id`, `name`, `base: Portion`, `nutrients: Nutrients`, `photoId?`, `revision`, `last: Portion`, `codes`, `pinned`, `compressed`, `exact: Map<Int,String>`, `partial: Set<Int>`, `saved`, `providerKey?`.
- `Portion`: `amount` (millionths), `unit`, `factor` (millionths; 1 = `SCALE`), `links: Map<String,String>`, `inBase: String?`.
- `Nutrients`: `kcal/protein/fat/carbs: Long?` (millionths) and `extras: Map<Int,Long>` (indices 4..18, millionths).
- All stored nutrition/quantity values use fixed 1,000,000 scale; `Product.exact` holds decimal strings (up to 50 integer/36 fractional digits) for compacted products. `Item.value()` scales per-reference values by `portion.baseQuantity()/base.amount` with `BigDecimal`, 24-digit HALF_UP division. `null`/missing = unknown; explicit 0 is known; `Product.partial` marks incomplete known values.
- `Settings.mealNames` is a four-element list (max 60 UTF-16 chars each); meal types/order are the fixed 0..3 slots. `Settings.grouping`/`starts` control presentation only.

The proposed snapshot is a **day restoration snapshot**, not a catalog backup. It carries entry snapshots and meal labels; it does not carry `Product` cards, photos, settings, batches, receipts, or journal.

## 2. Forward mapping (existing storage → snapshot)

### 2.1 Day envelope

| Existing source | Snapshot field | Mapping / exactness |
|---|---|---|
| `Batch.diaryDay` (for all affected batches) | `date` | Exact authoritative local date. A snapshot is produced for one `diaryDay`. |
| `Batch.iso` | entry `logged_at` | Parse `OffsetDateTime`; canonicalize to RFC 3339 with `Z` for zero offset and seconds always present. Instant, local date/time and offset are exact; original string spelling is normalized. |
| `Entry.editedIso ?: Batch.iso` (`DiaryRow.time()`) | entry `consumed_at` | Exact instant/offset; if `editedIso` is present it is used as `consumed_at`, otherwise `Batch.iso`. Cross-midnight dates are preserved and do not alter `date`. |
| `Batch.zone` | entry `zone` | Exact IANA/offset ID string; `ZoneId.of`-valid. |
| `Batch.offsetSeconds` | offset embedded in `logged_at`/`consumed_at` | Exact when the offset is a whole minute; encoded as `±HH:MM` or `Z`. A historical sub-minute offset cannot be represented in v1.0 and MUST be staged/reported rather than silently rounded. |
| `Settings.mealNames` (4 strings) | `meals[0..3].name` | Exact strings for the four fixed meal slots; `id`/`type` are `breakfast`,`lunch`,`dinner`,`snack`; `order` 0..3. |
| `Store.revision(day)` / local write | `revision` | Use an opaque token for the new snapshot content; existing per-day UUID may be adopted if content changes with it. No existing snapshot stores a stable revision. |
| Remote receipt for this date | `parent_revision` | Encrypted vault receipt / last confirmed remote `revision`, or `null` when none. Not in Room/Archive today. |
| Provider account + verified field | `mirror` | `provider: "intervals.icu"`, `account_id` from the authenticated athlete identity, `field_code` verified from field definition (proposed `NutriChadData`). Never from a credential. |
| (none) | `extensions` | Omit unless a client adds namespaced extension data under the policy. |

### 2.2 Entries

| Existing source | Snapshot field | Mapping / exactness |
|---|---|---|
| `Entry.id` | `id` | Exact opaque ID (UUID in current app). Stable across edits/moves. |
| `Entry.item.snapshot.name` | `name` | Exact string, no NFC/trim normalization, ≤180 code points (current app validates ≤180 UTF-16 units). |
| `Entry.item.meal` (`Int?` 0..3) | `meal` | 0→`breakfast`, 1→`lunch`, 2→`dinner`, 3→`snack`, `null`→`null` (unassigned). Exact. |
| day row ordering (`Store.load` uses `addedOrder`; UI uses `inDiaryOrder(settings)`) | `order` | Assign dense 0..N-1 in one chosen deterministic order. Recommended mapping: `addedOrder` (`Batch.createdAtMs`, `originalBatch ?: batch.id`, `originalPosition ?: position`, entry.id), independent of presentation settings. The snapshot stores the resulting explicit order. |
| `Entry.item.snapshot.base.amount` / `.unit` | `reference.amount` / `reference.unit` | Exact reference serving. Base `factor` is required `SCALE` (1) in the app, so no separate factor is needed. |
| `Entry.item.portion.amount` | `quantity.amount` | Raw millionths → canonical decimal string (`raw/10^6`), exact to stored 6 decimals. |
| `Entry.item.portion.unit` | `quantity.unit` | Exact unit string (including `г`, `порц.`, `named:*`). No translation. |
| `Entry.item.portion.factor` | `conversion_factor` | Millionths → decimal string (`factor/10^6`, ≤6 fractional digits); same unit must be `1`. |
| `Entry.item.portion.inBase` | `base_quantity` | If present and different from `quantity.amount * conversion_factor`; exact decimal string. Omit if absent or exactly equal (canonical rule). |
| `Entry.item.snapshot.nutrients.{kcal,protein,fat,carbs}` | `reference_nutrients[canonical key]` | Non-null Long millionths → canonical decimal. `null` → explicit `null` (unknown). |
| `Entry.item.snapshot.nutrients.extras[i]` | `reference_nutrients[aiNutrientKeys[i]]` | Present → canonical decimal (0 → `"0"`); absent → key omitted. Index mapping follows `AiRange.kt` (`4 alcohol_g` … `18 caffeine_mg`). |
| `Entry.item.snapshot.exact[i]` | `reference_nutrients[aiNutrientKeys[i]]` | Decimal string takes precedence over fixed nutrients, matching `Item.value()`. Exact up to 36 decimals. |
| `Entry.item.snapshot.partial` | `partial` | Set of indices → sorted canonical key array. Only present for compacted products in current validation. |
| `Entry.item.snapshot.compressed` | `kind` | `true` → `"compacted"`; `false` → omit (`"food"`). |
| `Entry.item.caffeineMg` | `nutrient_overrides.caffeine_mg` | Non-null millionths → exact consumed decimal string; omit when null. |
| `Entry.item.portion.links` | not stored | Unit-switching convenience map; omitted. |
| `Product.photoId`, `Product.id`, `Product.revision`, `Product.codes`, `Product.pinned`, `Product.saved`, `Product.providerKey`, `Product.last`, `Product.base.links` | not stored | Catalog/identity/photo/provider metadata excluded. |
| `Entry.editedIso` | `consumed_at` | Used as `consumed_at` when present (see above). Presence vs `editedIso == batch.iso` is not separately encoded. |
| `Entry.modifiedMs`, `Entry.originalBatch`, `Entry.originalPosition` | not stored (except optional `moved_from` if source date known) | Edit time, batch ID and original per-batch position are lost; source date of a moved entry is not recoverable from the archive after the source batch is removed. |
| `Entry.position`, `Batch.createdAtMs`, `Batch.updatedAtMs`, `Batch.eatenAtMs`, `Batch.id`, batch boundaries | not stored | Replaced by explicit `order`. Original session/batch grouping and creation/update instants are lost. |

### 2.3 Totals and deletions/moves/revisions

| Existing source | Snapshot field | Mapping / exactness |
|---|---|---|
| `dailyNutrition()/Store.totals()` (rounded 4-field Wellness summary, partial set) | `totals.day` / `totals.meals` | **Not copied.** Snapshot totals are re-derived from entries by the exact §6.4 rule over all 19 nutrients, unrounded, with day and per-meal groups. Existing summary numbers are rounded/limited to 4 fields and remain separate Wellness fields. |
| `Store.deleteEntry()` / `Archive.discard()` / `Settings.removed` | `tombstones` | Current storage removes `Line` rows; it does not persist a per-day deletion tombstone with reason/date. `Settings.removed` contains global `entry/<id>` markers, not a complete day-local tombstone history. A faithful snapshot **cannot be produced from current storage alone** for past deletions; future implementation must record tombstones when deleting. |
| `Store.edit(day=...)` / `moveEntry()` | `moved_to` / `moved_from` | Current move removes/reindexes the source batch and creates a new destination batch, retaining `originalBatch`/`originalPosition` on the moved entry but no source-day tombstone. The source date for `moved_from` and the source `moved_to` tombstone are **not recoverable** from current archive state; the pair must be recorded by future move bookkeeping. |
| `Preference` id 3 (`revisions` JSON per-day UUID) | `revision` | Can seed a snapshot revision token; changes on any day mutation. Not in ZIP archives. No `parent_revision` unless a remote receipt exists. |
| Encrypted `Providers` receipts (`icu/<hash>/<day>`) | `parent_revision` / conflict base | Separate from diary storage; account-scoped. Existing nutrition-summary ownership/conflict logic must remain separate from snapshot conflict handling. |
| Journal `Event` log | not stored | Local operation journal; excluded. |

## 3. Back mapping (snapshot → existing storage)

A conforming client can stage and then commit a snapshot as follows (this is a mapping description, not an implementation):

1. Validate the snapshot (strict parse, mirror/date binding, schema, semantic invariants, size). Verify `date` equals the target diary day and `mirror` matches the account/field.
2. Create one local diary batch (or one batch per entry if the client prefers; batch boundaries are not in the format) with `diaryDay = date`, `zone`/`iso`/`offsetSeconds` from an entry’s `zone`/`logged_at` (use a canonical timestamp), and generated batch ID(s). If multiple entries on one day have different zones/logged times, each may need its own batch to retain `Batch.zone`/`iso`; this is an implementation choice because batch grouping is not stored in the snapshot.
3. For each active entry, build an `Item` snapshot:
   - `Product.name = entry.name`; generate a local `Product.id` (or map to an existing card only by an explicit user/catalog rule; the snapshot has no product ID). Set `base = Portion(reference.amount, reference.unit, SCALE)`; `nutrients` from known decimal `reference_nutrients` (multiply by 1e6 to Long; reject/flag values not representable at 6 decimals unless the local model is extended); `exact`/`partial` only for `kind == "compacted"` if using current `Product` validation; `compressed = (kind == "compacted")`; set `photoId = null`, `providerKey = null`, `codes = []`, `last = base`, `pinned = false`, `saved = false` (catalog identity intentionally not restored). Current `Product.validate()` also requires at least one known nutrient (or compressed exact data); a snapshot entry with all nutrients omitted/unknown needs an explicit local representation before it can satisfy that existing validation.
   - `portion = Portion(entry.quantity.amount * 1e6, entry.quantity.unit, entry.conversion_factor * 1e6, inBase = entry.base_quantity)`; validate current model bounds. Rebuild only the links required to pass existing `Portion.checkLinks()`: a custom reference unit has a self-link `1` on `base`/`last`, and a custom selected unit has a link of its decoded conversion factor on `portion` (including a self-link `1` when it equals the reference). For ordinary built-ins the minimal map is empty. Preserve `inBase` exactly (up to 42 fractional places); the rest of the original unit-switching/density links remain intentionally outside scope.
   - `meal` = index of `entry.meal` (0..3) or `null`; `caffeineMg` = `entry.nutrient_overrides.caffeine_mg * 1e6` when present (6-decimal Long; values with >6 decimals are not exactly representable).
   - `Entry.id = entry.id`; `position`/order derived from `entry.order`; `editedIso` = `consumed_at` when it differs from `logged_at` (otherwise leave null); `modifiedMs` not restorable; `originalBatch`/`originalPosition` not restorable.
   - Use raw built-in unit codes (`г`, `мл`, `порц.` etc.), never `g`, `ml`, `serving` display aliases. A local UI may translate these codes, but must not change the stored wire value.
4. Recompute local totals from the restored items using the same source records; compare to snapshot `totals` before commit. Do not copy snapshot totals into the rounded Wellness summary fields; if syncing summary fields, keep existing ownership guards and report any remote totals conflict.
5. Tombstones: current Room/Archive has no tombstones table. A client MUST NOT silently drop tombstones; it must either keep them in a new local tombstone store (future implementation) or stage/reject a restore that would lose deletion/move intent. Moves require reading/validating source and destination snapshots; do not resurrect a tombstoned ID.
6. Never infer deletion from an absent day/entry, never overwrite unrelated local entries, and keep conflicts pending for user resolution.

## 4. Information that cannot be restored exactly

The following are intentionally or inherently not represented by `nutrichad.diary-day`; a lossless diary-entry round trip preserves the entry’s food name, quantity/unit/reference/factor/nutrients/overrides, meal, order, timestamps, zone, ID and explicit deletion/move intent, but not everything in the app:

1. **Catalog and media:** `Product.id`, `photoId`/Media bytes, `revision`, `providerKey`, `codes`, `pinned`, `saved`, `last`, `Product.base.links` beyond the minimal required custom-unit self-link, density/unit links, compressed-summary original row labels beyond the stored name.
2. **Settings:** goals, workouts/adjustments, themes/active theme, grouping mode and meal time starts, `mealNames` beyond the four names, caffeine model/half-life/targets, retention, hideChad, display percent/pounds, `removed` set, pending edits, connection credentials/account secrets, journal events/receipts.
3. **Batch internals:** batch IDs, batch boundaries/session grouping, `createdAtMs`, `updatedAtMs`, `eatenAtMs`, `Entry.position` within a batch, `Entry.originalBatch`, `Entry.originalPosition`, `Entry.modifiedMs`; display-time `inDiaryOrder`/`nextMorning` grouping is recomputed from presentation settings, not stored.
4. **Deletion/move history in current storage:** deleted row content, deletion timestamps/reasons, source-day tombstones, and a moved entry’s original batch/position/source date are not preserved by the current Room/Archive model; the snapshot format can represent them, but current storage cannot supply or apply them without new bookkeeping.
5. **Revision lineage/receipts:** existing per-day UUID revisions, remote ownership receipts, `parent_revision` history and journal events are not in the ZIP archive; the snapshot has one revision and optional parent only.
6. **Precision beyond current Room representation:** the snapshot allows up to 36 fractional digits for ordinary measured values and 42 for `base_quantity` (matching `Portion.inBase`); current Room `Product.nutrients`/`Portion` store 6 decimals, and `exact`/`partial` are only accepted for compacted products. Restoring a >6-decimal value into a normal `Product` loses precision unless the app model is extended; values >6 decimals in `conversion_factor`/`quantity.amount` likewise cannot be stored exactly in the current Long fields.
7. **Parsing/formatting normalization:** original `Batch.iso`/`editedIso` string spelling (e.g. missing seconds, `+00:00`) is normalized to canonical timestamps; `Portion.inBase` string spelling/precision may be normalized if equal to the derived product; `Entry.editedIso` presence when equal to `Batch.iso` is not recoverable.
8. **Rounded/human/AI exports:** TXT/PNG, `nutrichad.ai-range`, compact AI copy, and the rounded `kcalConsumed`/`protein`/`fatTotal`/`carbohydrates` Wellness summary are not lossless sources and cannot be converted back exactly.

## 5. Validation checklist for a future implementation

- Snapshot fixture `examples/01` round-trips through an in-memory Room-like model and back to byte-identical canonical JSON for the supported fields.
- Malformed/oversized/newer snapshots are rejected without modifying Room or the last confirmed remote snapshot.
- A deletion produces a tombstone, a move produces destination entry plus source tombstone with the same ID, and retrying the same upload is idempotent.
- Same-total content edits are detected; independent edits merge; delete-vs-edit, move-vs-edit and move-vs-move conflicts stay pending.
- Existing rounded Wellness summary sync keeps its ownership rules and reports conflicts rather than rewriting snapshot totals.
