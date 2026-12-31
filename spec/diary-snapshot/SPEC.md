# NutriChad per-day diary snapshot format — normative specification

- **Format identifier:** `nutrichad.diary-day`
- **Schema version:** `1.0`
- **Status:** specification only; no Android, web, network, UI, database or Intervals.icu implementation is included.
- **Issue:** [papa-promise/NutriChad#98](https://github.com/papa-promise/NutriChad/issues/98) (idea proposed by @vermilionjack)
- **Schema:** [nutrichad-diary-day.schema.json](nutrichad-diary-day.schema.json) (JSON Schema Draft 2020-12)
- **Fixtures and validator:** [fixtures/manifest.json](fixtures/manifest.json), [validate.mjs](validate.mjs)

The key words **MUST**, **MUST NOT**, **REQUIRED**, **SHOULD**, **SHOULD NOT**, **MAY** are normative requirements.

## 1. Purpose and scope

This specification defines one complete, self-contained, authoritative snapshot of a single local diary day for storage in a dedicated, account-scoped Intervals.icu Wellness TEXT field (proposed `NutriChadData`). It is a restore format, not a human-readable export and not the rounded AI export.

It is designed to be implemented independently by Android, web and other clients and to support a lossless diary round trip for the information in scope:

- local diary date and logging/consumption timestamps with timezone and UTC offset;
- stable per-entry IDs, food display names, meal associations and order;
- quantity, unit, reference serving, conversion factor and exact base-quantity override;
- source nutrition snapshot per reference serving and exact consumed totals;
- known zero, unknown, omitted, not-applicable and partial values;
- explicit deletion tombstones and cross-date moves;
- deterministic serialization, revision metadata and conflict detection without claiming atomic multi-writer consistency.

Out of scope: application synchronization code, UI, Room schema migrations, network clients, backend services, photos, food catalog cards, provider payloads, unrelated settings, encryption, compression, and uploading or restoring full backups.

The existing ZIP archive remains the full backup. The existing `nutrichad.ai-range` stream, compact clipboard JSON, TXT and PNG exports remain distinct (see §13).

## 2. Design principles (Ponytail)

1. **Ground every field in the existing model.** The 19 nutrient keys, fixed meal slots, per-entry nutrient override, fixed-scale quantities and reference portions come from the current NutriChad model (`Store.kt`, `Diary.kt`, `AiRange.kt`, `ADR.md`).
2. **Simple and stable over speculative abstraction.** No per-provider schemas, no compression layer, no encryption inside the payload, no assertion or source metadata beyond what restore and conflict handling need.
3. **Exact where it matters.** All measured quantities, factors and nutrients are canonical decimal strings, never JSON floating-point numbers, and are never prematurely rounded.
4. **Immutable per-day snapshot.** The payload is one complete day. A missing day or missing field is never interpreted as deletion.
5. **Testable.** Every invariant has a fixture or a validator check. The shipped validator is dependency-free.

## 3. Top-level object

A snapshot is a single JSON object. Unknown properties are forbidden outside `extensions`.

| Field | Type | Required | Meaning |
|---|---|---|---|
| `format` | string, const `"nutrichad.diary-day"` | yes | Format identifier. Distinct from schema version. |
| `schema_version` | string `"1.0"` | yes | Schema major.minor version. Distinct from format and data revision. |
| `mirror` | object | yes | Account-scoped mirror identity (§3.1). |
| `date` | string `YYYY-MM-DD` | yes | Authoritative local diary date of this snapshot. Must be a real calendar date. |
| `revision` | string | yes | Opaque snapshot/data revision token (§3.2). |
| `parent_revision` | string or `null` | yes | Revision of the last confirmed remote snapshot this snapshot was derived from; `null` when none existed. |
| `meals` | array of 4 meal objects | yes | Meal definitions and order (§4). |
| `entries` | array of entry objects | yes | Active entries on this date; may be empty. |
| `tombstones` | array of tombstone objects | yes | Explicit deletions and move-source markers on this date; may be empty. |
| `totals` | object | yes | Derived day and per-meal totals (§6.4). |
| `extensions` | object | no | Namespaced additive extension data (§10–11). Omit when empty. |

Canonical top-level key order is the table order above (`extensions` last when present).

### 3.1 Mirror identity

`mirror` is required and has exact keys `provider`, `account_id`, `field_code`:

| Field | Type | Required | Meaning |
|---|---|---|---|
| `provider` | const `"intervals.icu"` | yes | Provider of the Wellness field. v1.0 is Intervals.icu-specific; other providers would use a new schema major or extension. |
| `account_id` | string, `^[A-Za-z0-9][A-Za-z0-9._:-]{0,99}$` | yes | Opaque account/athlete identifier returned by the provider for the authorized account. Not a credential. |
| `field_code` | string, `^[A-Z][A-Za-z0-9]{0,63}$` | yes | Dedicated Wellness field code (proposed `NutriChadData`). Must match the field actually verified in the account. |

The tuple `(provider, account_id, field_code)` is the mirror identity. Before accepting or overwriting a snapshot, a client MUST recompute it from the authorized account and verified field definition and fail closed on mismatch. A snapshot MUST NOT be imported into a different account or field.

Entry IDs are scoped to the mirror. The same opaque entry ID in another mirror is a different logical entry. Snapshots from a different mirror MUST be rejected, not merged.

### 3.2 Revision semantics

- `revision` is an opaque non-empty ASCII token (`^[A-Za-z0-9][A-Za-z0-9._:-]{0,99}$`), scoped to `(mirror, date)`. Clients SHOULD generate UUIDs or collision-resistant random tokens. It is a data revision, not a schema version.
- A writer MUST assign a new `revision` whenever any observable diary content in the snapshot changes: active entries, tombstones, entry order, names, quantities, units, meals, timestamps, nutrients, overrides, totals, or date. The revision MAY remain the same when the snapshot content is byte-for-byte semantically identical.
- `parent_revision` MUST be `null` when the writer had no previously confirmed remote snapshot for this mirror/date. Otherwise it MUST equal the `revision` of the last confirmed remote snapshot the writer read and based this snapshot on. `parent_revision` MUST NOT equal `revision`.
- Reusing one revision for two different canonical snapshots is a violation. A reader that sees the same `revision` with a different content hash/serialization MUST treat it as `revision_content_mismatch` / conflict and MUST NOT overwrite.
- Revision equality is a convenience for “no change observed”. It is not a compare-and-swap guarantee: Intervals.icu’s documented Wellness endpoint has no conditional-write token (§8.3).

## 4. Meals and ordering

`meals` is REQUIRED and MUST contain exactly four objects in the fixed order `breakfast`, `lunch`, `dinner`, `snack`, with `order` 0, 1, 2, 3 respectively. Each object has:

| Field | Type | Required | Meaning |
|---|---|---|---|
| `id` | enum `breakfast`, `lunch`, `dinner`, `snack` | yes | Stable meal ID referenced by entries. |
| `type` | same enum | yes | Meal semantic type; in v1.0 it MUST equal `id`. |
| `name` | string, at most 60 Unicode code points | yes | Display label, including user-customized or localized labels; may be empty. Treated as untrusted text. |
| `order` | integer 0..3 | yes | Display/meal order; MUST equal the array index. |

Meal labels are customizable; the four IDs/types are fixed to match the existing app’s four meal slots. A day with no entries still carries the four meal definitions so meal labels are not lost.

Each entry has `meal`: one of `breakfast`, `lunch`, `dinner`, `snack`, or `null` (unassigned). `null` is REQUIRED to be present for unassigned entries and maps to the diary’s ungrouped/free state; it is not omitted.

Entry `order` is a dense integer sequence `0..N-1` over `entries`, unique and sorted ascending in the array. It defines the snapshot’s authoritative display/restore order. Time-based grouping and other view settings are not part of this format (§14).

Tombstones are sorted ascending by `id` using Unicode code point order (all IDs are ASCII, so byte order agrees). `partial` arrays are sorted in the canonical nutrient-key order of §6.1.

## 5. Entry object

An active entry is one logged diary item. Required keys must be present; optional keys are omitted in canonical form when absent/default/empty.

| Field | Type | Required | Meaning |
|---|---|---|---|
| `id` | string, `^[A-Za-z0-9][A-Za-z0-9._:-]{0,99}$` | yes | Stable opaque logical entry ID (§5.1). |
| `name` | string, at most 180 Unicode code points | yes | Exact food display name. No normalization, trimming or case folding. Untrusted text. May be empty, matching the app’s unnamed display. |
| `meal` | meal ID or `null` | yes | Explicit meal association; `null` = unassigned. |
| `order` | integer ≥ 0 | yes | Dense global order within the day. |
| `kind` | enum `"food"` or `"compacted"` | no | Default `"food"`; omit in canonical form for food. `"compacted"` marks a synthetic aggregate entry from the app’s COMPACT operation. |
| `moved_from` | string `YYYY-MM-DD` | no | Source diary date of a cross-date move; present on the destination active entry. Must differ from snapshot `date`. |
| `quantity` | portion object | yes | Amount eaten: `{ "amount": decimal, "unit": unit }`. |
| `reference` | portion object | yes | Reference serving for `reference_nutrients`: `{ "amount": decimal, "unit": unit }`. |
| `conversion_factor` | decimal string | yes | Positive ratio: one `quantity.unit` equals this many `reference.unit`. MUST be `"1"` when `quantity.unit == reference.unit`. |
| `base_quantity` | decimal string | no | Exact consumed quantity expressed in `reference.unit`. Canonical writer emits it only when it differs from `quantity.amount * conversion_factor` (e.g. the app’s `Portion.inBase` preserves precision lost by a rounded factor). |
| `logged_at` | canonical timestamp | yes | When the entry was logged/saved, with numeric offset or `Z` (§7). |
| `consumed_at` | canonical timestamp | yes | Actual consumed/displayed event time, preserving the app’s edited time; may be on a different local date (cross-midnight). |
| `zone` | IANA timezone or offset ID | yes | Zone in which the entry was logged (`Europe/Moscow`, `UTC`, `Z`, or `±HH:MM`). |
| `reference_nutrients` | nutrient map | yes | Source nutrition snapshot per one `reference` serving (§6). |
| `partial` | array of nutrient keys | no | Nutrient keys whose known values in `reference_nutrients` are partial subtotals (`Product.partial`). Omit when empty. |
| `nutrient_overrides` | override map | no | Known consumed values that replace scaled source values, e.g. the app’s per-entry `caffeineMg` override. Values are final consumed values, not per-reference values. Omit when empty. |

Portion objects have exact keys `amount` (canonical decimal string, > 0 and < 100,000,000) and `unit` (string, one of the raw built-in codes below or `named:<label>`, 1..106 Unicode code points, no ISO control characters, preserved verbatim). Built-in app unit codes include `г`, `мл`, `шт`, `порц.`, `уп.`, `ст. л. (15 мл)`, `kg`, `mg`, `oz`, `lb`, `l`, `cl`, `dl`, `tsp`, `cup`, `glass`, `usCup`, `flOz`, `slice`, `scoop`, `bottle`, `can`, `bar`, `bowl`, `handful`, `drop`, `impFlOz`, `usTsp`, `usTbsp`, `auTbsp`, `impCup`; custom units use `named:<label>`. The format does not normalize or translate units; `г` remains `г` and `named:large scoop` remains exact. Use the raw built-in codes on the wire, not localized display aliases (e.g. `г`, not `g`; `мл`, not `ml`; `порц.`, not `serving`). Clients localize for display only. For a `named:` selection, restore the single required local reference-unit link from `conversion_factor` (self-link `1` for the reference unit); this is enough to reconstruct the recorded portion, not the original interactive link catalogue or density settings.

`conversion_factor` and `quantity.amount` are positive decimals below 100,000,000. `base_quantity` is positive and supports up to 18 integer and 42 fractional digits, matching the existing `Portion.inBase` contract. Other decimal fields retain the 36-fractional-digit bound. If `base_quantity` is present and equals `quantity.amount * conversion_factor` exactly, a canonical snapshot MUST omit it (validator code `base_quantity_redundant`). `reference.amount` is positive and below 100,000,000.

### 5.1 Stable opaque entry IDs and lifetime

- An entry ID is immutable for the logical entry across edits, date moves, deletion and re-creation of an entry copy only if the copy is the same logical entry. Clients MUST NOT derive an ID from a name, row index, timestamp or provider food ID.
- IDs are unique within a snapshot across active entries and tombstones. The same ID MUST NOT be both active and tombstoned on one date.
- A tombstoned ID MUST NOT be reused for a new logical entry in the same mirror. Re-adding a deleted food requires a new ID, preventing accidental resurrection.
- An entry moving between dates keeps its ID and is active on exactly one date. It MUST NOT be active on two dates at once.
- On collision of a new ID with an existing snapshot or tombstone, the writer MUST fail closed / regenerate before writing; never merge two distinct entries silently.

### 5.2 Entry order

`entries` MUST be sorted by ascending `order`, and order values MUST be the dense sequence `0..entries.length-1`. When a client deletes or moves an entry, it renumbers remaining entries densely. Conflict detection compares entry content ignoring the dense `order` index, then compares relative order of surviving common IDs separately (§8.3), so deleting or adding entries alone does not create false reorder conflicts.

## 6. Nutrients, units, states and totals

### 6.1 Canonical nutrient keys and units

There are exactly 19 canonical nutrient keys in v1.0. The key suffix defines the unit; there is no separate unit map.

| Key | Unit | Key | Unit |
|---|---|---|---|
| `kcal` | kcal | `saturated_fat_g` | g |
| `protein_g` | g | `polyols_g` | g |
| `fat_g` | g | `potassium_mg` | mg |
| `carbs_g` | g | `calcium_mg` | mg |
| `alcohol_g` | g | `magnesium_mg` | mg |
| `fiber_g` | g | `iron_mg` | mg |
| `sugars_g` | g | `vitamin_d_ug` | µg |
| `salt_g` | g | `vitamin_c_mg` | mg |
| `sodium_mg` | mg | `vitamin_b12_ug` | µg |
| | | `caffeine_mg` | mg |

All nutrient values are nonnegative canonical decimal strings below 100,000,000 for normal per-entry source/override values. Compacted entries may carry reference nutrient values with up to 50 integer and 36 fractional digits (the current `Product.exact` storage bound); consumed overrides remain bounded below 100,000,000. Totals are exact sums and may exceed those bounds; the 64 KiB size limit bounds them.

### 6.2 Value states

A nutrient map (`reference_nutrients` or a totals group’s `nutrients`) is a JSON object whose keys are canonical nutrient keys. For each key:

| State | Representation | Total effect |
|---|---|---|
| Known nonzero | canonical decimal string, e.g. `"13.5"` | Contributes exact value; complete if no blockers. |
| Known zero | decimal string `"0"` | Contributes zero; known, **not** unknown. |
| Unknown | `null` | Does not contribute. If other known values exist, result is partial; if none, result is `null`. |
| Omitted | key absent | Does not contribute. Blocks completeness like unknown; if all entries omit it, total key is omitted. Distinct in payload from explicit `null`. |
| Not applicable | string `"n/a"` | Does not contribute and does not block completeness. If all entries are not applicable (and none known/unknown), total is `"n/a"`. |
| Partial known | decimal string, key also listed in sibling `partial` array | The value is a known subtotal; it contributes but the total is partial. A key in `partial` MUST have a known decimal value, never `null`/`n/a`/absent. |

Precedence for totals when no entry contributes a known value: any `unknown` → `null`; else any `n/a` → `"n/a"`; else all omitted → key absent. A `partial` list SHOULD be omitted when empty and MUST be sorted in the canonical nutrient-key order.

### 6.3 Computing an entry’s consumed values

`reference_nutrients` holds values **per one `reference` serving**. For each nutrient key:

1. If `nutrient_overrides` contains the key, the consumed value is that override decimal value (already final, not scaled). This preserves `Item.caffeineMg` and future entry-level overrides.
2. Otherwise, if the reference state is known with value `N`, let `A = reference.amount`, and `B = base_quantity` if present, else `B = quantity.amount * conversion_factor`. Compute
   `consumed = round_half_up_24(N * B / A)`
   using exact decimal arithmetic; the quotient is rounded to at most 24 digits after the decimal point, half-up (ties away from zero for nonnegative values), then trailing zeros are removed. This matches the app’s `BigDecimal.divide(..., 24, HALF_UP)`.
3. Otherwise the consumed state is the reference state (`unknown`, `n/a` or `omitted`).

If a key is in `partial`, the entry contribution is partial and the key MUST have a known decimal source value per §6.2. Zero is a known contribution and never treated as missing.

### 6.4 Deriving day and meal totals

For each group (day = all entries; each meal = entries with that meal ID; `unassigned` = entries with `meal: null`):

1. If at least one entry has a known consumed value for key `k`: sum the exact consumed decimals (no rounding at summation), emit the canonical sum string; add `k` to `partial` iff any entry for that key is `unknown`, `omitted`, or has `partial` containing `k`. Entries that are `n/a` do not make a known total partial.
2. Else if any entry is `unknown`: emit `null`.
3. Else if any entry is `n/a`: emit `"n/a"`.
4. Else (all entries omitted, or the group has no entries): omit the key.

`totals` is REQUIRED and contains:
- `day`: `{ "nutrients": {...}, "partial": [...]? }` over all entries;
- `meals`: object with exactly the keys `breakfast`, `lunch`, `dinner`, `snack`, `unassigned`, each a totals group in canonical key order.

An empty intentional day has `entries: []`, all totals groups `{"nutrients":{}}`, and no `partial`. A client MUST recompute all totals from `entries` and reject a snapshot whose stored totals differ (`totals_mismatch`). Stored totals are never trusted as independent truth.

## 7. Dates, timestamps and timezone

- `date` is the **authoritative local diary date**. It is never derived from a timestamp and never changes when an entry’s consumed timestamp crosses midnight.
- `logged_at` is the time the entry was originally logged/saved; `consumed_at` is the event time used for diary display/ordering, including an edited time. Both are full RFC 3339 date-times with an explicit offset or `Z`:
  `YYYY-MM-DDTHH:MM:SS(.fraction)?(Z|±HH:MM)`. Use `Z` for zero offset (never `+00:00`); seconds are always present; fractional seconds are 1–9 digits with trailing zeros removed; omit the fraction when zero. Validate the calendar date, time and offset (offset at most 18:00).
- `zone` is the IANA time zone (e.g. `Europe/Moscow`, `America/New_York`) or a fixed offset ID (`Z`, `+03:00`). It is distinct from the offset embedded in the timestamp and preserves DST context.
- Cross-midnight entries are legal: for example snapshot `date: "2026-12-27"` may contain `consumed_at: "2026-12-28T02:28:00+03:00"`. The diary date remains `2026-12-27`.
- Original Java timestamp/zone strings are preserved by value; noncanonical spelling (`+00:00`, omitted seconds) is normalized to the canonical representation above, which is lossless for instant + offset + zone.

## 8. Tombstones, moves and conflict handling

### 8.1 Tombstones

`tombstones` is an array (may be empty) of objects with keys:

| Field | Type | Required | Meaning |
|---|---|---|---|
| `id` | entry ID | yes | Logical entry ID being deleted or moved. |
| `reason` | enum `"deleted"`, `"moved"` | yes | Explicit intent. |
| `moved_to` | date string | required iff `reason == "moved"`; forbidden when `"deleted"` | Destination diary date of a move; must be a real date and differ from snapshot `date`. |

Tombstones are sorted by `id`. Deleting an entry leaves its tombstone in the source day snapshot. Absence from `entries` is never proof of deletion; only a tombstone is. Tombstones have no deleted payload/timestamp (the existing app does not preserve deleted row content, and retaining less data is safer).

### 8.2 Cross-date moves

A move is represented by two coordinated snapshots:

- **Source day:** the entry is removed from `entries`; `tombstones` gains `{ "id": X, "reason": "moved", "moved_to": "DEST" }`.
- **Destination day (`DEST`):** `entries` gains the same logical `id` X with `moved_from: "SOURCE"` and the entry’s full current fields; the ID is not tombstoned there.

A writer applies/keeps both sides; a partial upload where only one side landed MUST be detected as an incomplete move and kept pending/retryable, never silently treated as duplicate or resurrection. Two active entries with the same ID on different dates are a conflict. `moved_from` and `moved_to` must agree when both sides are available.

### 8.3 Revision and conflict detection without CAS

Intervals.icu’s documented Wellness PUT has no compare-and-swap/If-Match token. This format therefore **does not claim atomic multi-writer consistency**. Two writers can both read the same revision and both PUT; the later PUT can overwrite the earlier one. The format makes divergence detectable and mergeable after the fact:

1. Each client persists, per mirror/date, the **last confirmed base snapshot** (including revision, mirror, date, meals, relative entry order, entries, tombstones and opaque extensions).
2. On read, if the remote canonical content/revision equals the local last-confirmed base and there are no local pending changes, the read is a no-op (idempotent).
3. If the remote changed and local has no changes, stage/import the remote snapshot (after validation).
4. If both local and remote changed relative to the last confirmed base, perform a three-way diff by entry ID over `base`, `local`, `remote`:
   - changes on different IDs merge without conflict;
   - identical changes on both sides agree (idempotent);
   - only one side changed an ID → take that side;
   - both sides changed the same ID differently → conflict, stay pending until the user resolves it.
5. Entry equality for this comparison ignores `order` (renumbering is not an edit conflict); all other entry fields and tombstone state count. The comparison MUST have the same mirror and diary date (`scope_conflict`), and reusing a revision for different canonical content is `revision_content_mismatch`. If an ID present in the base disappears without an explicit tombstone, retain the prior data and stage `missing_deletion_marker`, not a deletion. Conflict codes:
   - active vs active different → `entry_conflict`;
   - deleted tombstone vs active edit → `delete_edit_conflict`;
   - moved tombstone vs active edit → `move_edit_conflict`;
   - moved tombstone vs moved tombstone with different `moved_to` → `move_conflict`;
   - any other divergence on the same ID → `conflict`.
   - compare the relative order of base IDs that are still active in both branches, independent of dense-index renumbering. A one-sided reorder is preserved; different simultaneous reorders of these surviving IDs are `entry_order_conflict` and remain pending. Identical reorder changes agree. Preserve insertion order for independent new entries; retain each branch’s relative order where compatible, or stage a conflict if those constraints cannot be combined.
   - compare each meal label separately and each top-level opaque extension namespace relative to the base: a one-sided change is preserved; identical changes agree; divergent simultaneous changes are `meal_name_conflict` or `extension_conflict`. Do not silently drop either change.
6. For moves, read/validate source and destination dates together: a tombstone pointing to `DEST` without the matching active ID there (or an active entry with `moved_from` without the matching source tombstone) is an incomplete move conflict/pending state. `move_edit_conflict` and `move_conflict` apply as above; two active entries with the same ID on different dates are `move_conflict`.
7. Same-total edits still count as edits because the full entry content (name, quantity, units, nutrients, timestamps, meal, tombstones) is compared. Remote Wellness summary fields (`kcalConsumed`, `protein`, `fatTotal`, `carbohydrates`) are not part of this snapshot; the integration MUST compare snapshot totals with those remote summary fields separately, retain existing ownership guards, and report a remote totals conflict rather than rewriting either to look consistent.

Before a PUT, a client SHOULD re-read the day, recheck mirror, selected date, local revision and last observed remote revision, and fail closed on foreign/unrecognized data. Rechecks reduce races but are not CAS. After PUT, read back and confirm the stored value; a failed or unconfirmed write remains retryable and MUST NOT be marked successful, and MUST NOT erase the last confirmed snapshot. Pending work is scoped to the mirror/account and never replayed automatically after connecting as a different athlete.

## 9. Deterministic serialization and size

### 9.1 Canonical JSON

The stored field value is UTF-8 without BOM, one minified JSON object: no insignificant whitespace, no trailing newline, no duplicate object keys, no unpaired surrogates, no invalid UTF-8. Parsers MUST reject malformed JSON, duplicate keys, lone surrogates, BOM and invalid UTF-8.

- **String escaping:** escape `"` as `\"`, `\` as `\\`, controls U+0008/U+0009/U+000A/U+000C/U+000D with short escapes, other U+0000–U+001F as lowercase `\u00xx`, and U+2028/U+2029 as `\u2028`/`\u2029`; emit all other characters as raw UTF-8 (no `\u` escaping of ordinary non-ASCII, no `/` escaping). Do not normalize Unicode (preserve combining sequences, RTL marks, emoji, spaces exactly).
- **Numbers:** JSON numbers are used only for `order` (integer). Every measured amount, factor and nutrient/total is a string matching `^(?:0|[1-9][0-9]*)(?:\.[0-9]{0,35}[1-9])?$` (no exponent, plus sign, leading zero, trailing fractional zero, or negative; max 100 chars; zero is `"0"`). No JSON floating point appears anywhere.
- **Dates/timestamps:** canonical forms in §7.
- **Nutrient maps:** only present keys, emitted in the canonical 19-key order of §6.1. `partial` arrays are emitted in that same order.
- **Object key order:**
  - top: `format`, `schema_version`, `mirror`, `date`, `revision`, `parent_revision`, `meals`, `entries`, `tombstones`, `totals`, `extensions` (last, only when non-empty);
  - `mirror`: `provider`, `account_id`, `field_code`;
  - each meal: `id`, `type`, `name`, `order`;
  - each entry: `id`, `name`, `meal`, `order`, `kind` (only `compacted`), `moved_from` (when present), `quantity`, `reference`, `conversion_factor`, `base_quantity` (only when it differs from `quantity.amount * conversion_factor`), `logged_at`, `consumed_at`, `zone`, `reference_nutrients`, `partial` (if non-empty), `nutrient_overrides` (if non-empty);
  - portion: `amount`, `unit`;
  - tombstone: `id`, `reason`, `moved_to` (only when moved);
  - totals: `day`, `meals`; totals group: `nutrients`, `partial` (if non-empty); `totals.meals` keys: `breakfast`, `lunch`, `dinner`, `snack`, `unassigned`.
- **Array order:** `meals` fixed order; `entries` ascending `order`; `tombstones` ascending `id`; `partial` canonical nutrient order; `extensions` object keys sorted code-point order, and every nested extension object recursively sorted.
- **Optional omission:** omit `extensions` when empty, `partial` when empty, `nutrient_overrides` when empty, `kind` when `food`, `base_quantity` when it equals the derived product, and optional keys not applicable. Canonical writers must produce byte-identical output for the same semantic snapshot.

### 9.2 Size validation and safe rejection

- A canonical snapshot’s UTF-8 length MUST be **≤ 65,536 bytes (64 KiB)**.
- When embedding the snapshot as a JSON string value in a provider request, clients MUST also compute the escaped UTF-8 request size and reject before sending if the exact escaped field string exceeds the client’s proven request budget; the reference upper bound is 6 × 65,536 = 393,216 UTF-8 bytes for the escaped string (`payload_escaped_too_large`).
- Rejection codes are `payload_too_large` / `payload_escaped_too_large`. On rejection a client MUST NOT truncate the snapshot, split the day into multiple fields, silently drop entries, or erase the last confirmed remote snapshot. It MUST report the date and error category (not the raw payload) and leave the day retryable/failed.
- The 64 KiB value is an application/format budget chosen from measured worst-case day fixtures (the valid near-limit fixture is 62,363 bytes; the oversize fixture is 68,803 bytes) with headroom, not a claim about the provider’s undocumented server limit. The real Intervals.icu limit/escaping behavior remains a service-spike question (§16). A previous observed probe accepted much larger values without truncation; that observation alone is not the budget rule.

## 10. Version compatibility, migrations and malformed data

`format` identifies the family. `schema_version` is a major.minor string.

- Current specification and schema: `format = "nutrichad.diary-day"`, `schema_version = "1.0"`.
- **Format mismatch** → reject `unsupported_format`.
- **Malformed/missing schema_version** (not `major.minor`) → reject `malformed_version`.
- **Unsupported newer major** (`major > 1`) → reject `unsupported_newer_schema`; skip and report; never overwrite or downgrade the remote value. Same for an unsupported newer minor (`1.y`, `y > 0`) until a schema/migration for it is shipped: a 1.0 client MUST NOT restore or rewrite it and SHOULD report `unsupported_newer_schema`/`unsupported_newer_minor`, preserving the remote snapshot untouched. (A future reader may read known fields read-only.)
- **Older major** (`major < 1`): only a migration with committed fixtures may be applied; otherwise reject `unsupported_older_schema`. Migrations are deterministic, applied on read locally; historical Wellness values are not automatically rewritten.
- **Backward-compatible additions:** optional fields and new values may be added in a new minor version only when absent values preserve 1.0 semantics. Breaking changes (renaming/removing/reinterpreting fields, changing units or totals rules, changing required meaning) require a new major and a new schema. Backward-compatible does not mean an old reader may silently drop unknown data; old readers fail closed on future minors rather than corrupting round-trips.
- **Malformed data:** invalid UTF-8, BOM, invalid JSON, duplicate keys, unpaired surrogates, schema violations or semantic-invariant violations cause rejection of the whole snapshot; no partial restore. Clients MUST NOT interpret a missing day/field/entry as deletion. They SHOULD log only date and error category (never raw diary names/payloads).
- **Extensions:** top-level `extensions` is an optional namespaced object (`^[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*$` keys; values are null/string/boolean/arrays/objects, nested keys `^[A-Za-z0-9][A-Za-z0-9._:-]{0,99}$`, no JSON numbers, strings ≤4096 code points, arrays ≤128 items). Extensions do not change core validation/semantics; readers MUST ignore unknown extension keys for semantics and MUST preserve them on round-trip. Extension values MUST NOT contain credentials, device paths, secrets, photos, provider payloads or unrelated settings. The reference validator rejects explicit reserved keys (case-insensitive, punctuation-insensitive): `api_key`, `access_token`, `refresh_token`, `password`, `authorization`, `client_secret`, `private_key`, `device_path`, `provider_payload`. This is a narrow structural guard, not a way to detect arbitrary secrets in opaque strings; writers remain responsible for their extension content. Adding extension keys is backward-compatible within v1.0.
- Unknown core properties outside `extensions` are malformed (fail schema). The only supported v1.0 extension extension-policy exception is the top-level `extensions` object.

## 11. Security, privacy and untrusted data

- **Exclude:** API keys, tokens, passwords, account secrets, emails, device/file paths, photos/thumbnails/hashes, raw provider responses, provider keys/barcodes, catalog cards, settings unrelated to this day (goals, workouts, themes, caffeine model, etc.), logs and database internals. `mirror.account_id` is the minimal non-secret account-scoped identifier required to bind the snapshot; it MUST be verified against the authenticated account before use.
- All imported strings (names, meal labels, units, zone, IDs, extension strings) are untrusted data: never execute, evaluate, resolve as HTML/markdown, or concatenate into queries/commands. Preserve them exactly for round-trip; escape at display time. Enforce the code-point limits and reject control characters in units/IDs as specified.
- Do not log raw payloads or personal diary values; report only date and error category. Read-back verification compares the exact stored value; never include credentials in the field.
- Field provisioning is fail-closed: verify the dedicated field’s actual code, type (`text`), visibility/identity and uniqueness before use; never adopt/overwrite/delete unrelated Wellness fields. Only explicitly owned fields are updated. One installation should be the writer for a given account; others may download. No claim of enforced multi-writer protection.

## 12. Semantic invariants JSON Schema cannot express

The JSON Schema enforces structure, types, patterns, key sets and basic ranges. The validator enforces these additional normative invariants (error code in parentheses):

1. Real calendar dates (`date_invalid`), real timestamp date/time/offset (`timestamp_invalid`), canonical timestamp spelling (`timestamp_noncanonical`) and valid IANA/offset zone (`zone_invalid`).
2. Strict UTF-8 (no BOM, invalid bytes), duplicate JSON key rejection (`duplicate_json_key`), unpaired surrogate rejection (`unpaired_surrogate`) — parser-level.
3. Exact canonical serialization match (`non_canonical_serialization`) and size/escaped-size bounds (`payload_too_large`, `payload_escaped_too_large`).
4. Meal definitions exactly `breakfast/lunch/dinner/snack` with `order` 0..3 and `id == type` (`meal_definition_invalid`; schema alone permits arbitrary enum combinations).
5. Unique entry IDs (`duplicate_entry_id`), unique tombstone IDs (`duplicate_tombstone_id`), disjoint active/tombstone IDs (`entry_tombstone_id_overlap`).
6. Dense entry order 0..N-1 (`order_not_dense`) and sorted arrays (`entries_not_sorted`, `tombstones_not_sorted`).
7. Positive amounts/factors (`nonpositive_amount`), normal entry-level `< 100,000,000` and compacted exact source bounds (`value_out_of_range`), same-unit factor exactly `"1"` (`same_unit_factor_not_one`), no redundant `base_quantity` (`base_quantity_redundant`).
8. `partial` keys must have known decimal values (`partial_without_known_value`).
9. Move dates valid and different from the snapshot date (`moved_to_invalid`, `moved_to_same_date`, `moved_from_invalid`, `moved_from_same_date`).
10. `parent_revision != revision` (`revision_parent_cycle`).
11. Re-derived day and all five meal totals must equal stored totals (`totals_mismatch`).
12. Version/format prechecks (`unsupported_format`, `malformed_version`, `unsupported_newer_schema`, `unsupported_older_schema`, `unsupported_schema_version`).
13. Cross-snapshot conflict detection (three-way merge) cannot be expressed by one schema; fixtures cover mirror/date, reused revisions, missing deletion markers, meal labels, relative order, extensions, and entry/delete/move conflicts (§8.3). The reference validator rejects explicit reserved extension keys (`forbidden_extension_key`; §10).

An independent strict Ajv 8.20.0 Draft 2020-12 check compiles the schema and accepts all 20 positive fixtures. Of 33 negative fixtures, three fail strict decoding/parsing, ten are rejected structurally and twenty require the reference validator’s parser, semantic, or canonical checks. JSON Schema alone is not the complete validator.

## 13. Distinction from existing human/AI exports

| Format | Purpose | Why not this restore format |
|---|---|---|
| `nutrichad.diary-day` (this spec) | Complete per-day restore snapshot in Wellness TEXT | Exact decimals, IDs, units, reference serving, tombstones/moves, revisions. |
| `nutrichad.ai-range` v1 (`AiRange.kt`) | Multi-day streamed AI report | Rounded/derived day sums/partial lists, no stable entry IDs/tombstones/moves, human/AI oriented; not lossless restore. |
| Compact AI copy v1 (`CompactAiCopy.kt`) | Clipboard-sized range/day JSON | Rounds kcal/macros, `-` unknown sentinel, 3,500-char/96 KiB clipboard caps, omits IDs/meals structure and reference/portion precision. |
| Day TXT/PNG (`DayShare.kt`) | Human sharing | Rounded display values, no machine restore fields. |
| ZIP `nutrichad.json`/photos (`Transfer.kt`, `Archive` v1) | Full device backup | Includes photos, food cards, settings, other app data; not account-scoped, not a single-day Wellness TEXT value. |

Do not use any rounded/AI/human export to reconstruct this snapshot, and do not treat this snapshot as a substitute for the full ZIP backup.

## 14. Mapping to existing NutriChad storage

The full mapping table, back-mapping notes and the exact list of non-restorable information are in [MAPPING.md](MAPPING.md). Summary: the format is derived from `Batch`/`Entry`/`Item`/`Product`/`Portion`/`Nutrients`/`Settings.mealNames`, while catalog cards, photos, goals/workouts/themes, batch internals and current deletion/move bookkeeping are intentionally outside the snapshot.

## 15. Examples and fixtures

Complete canonical minified examples (each file is byte-exact canonical serialization):

| Example | Demonstrates |
|---|---|
| [examples/01-normal-day.json](examples/01-normal-day.json) | Normal day with four entries, meal associations, conversion factor (`шт`→`г`), known zero, extra nutrients, derived day/meal totals. |
| [examples/02-custom-meals.json](examples/02-custom-meals.json) | Custom meal labels (Unicode), custom `named:` unit, `cup` factor, unassigned entry. |
| [examples/03-unknown-nutrients.json](examples/03-unknown-nutrients.json) | Known zero, explicit `null` unknown, `"n/a"`, omitted keys, entry `partial`, and partial vs complete/not-applicable totals. |
| [examples/04-timezone-cross-midnight.json](examples/04-timezone-cross-midnight.json) | Diary date `2026-12-27` with next-day consumed time, separate `logged_at`, multiple zones/offsets and `Z`. |
| [examples/05-deletion-and-move-source.json](examples/05-deletion-and-move-source.json) | Explicit `deleted` tombstone, `moved` tombstone to next date, `moved_from` incoming entry. |
| [examples/06-deletion-and-move-destination.json](examples/06-deletion-and-move-destination.json) | Destination side of the same stable logical ID with `moved_from`. |
| [examples/07-empty-intentional-day.json](examples/07-empty-intentional-day.json) | Intentional empty snapshot: empty arrays, empty totals groups, meal definitions retained. |

Positive fixtures: `fixtures/valid/precision-boundary.json` (36-decimal source, exact `base_quantity`, override zero), `fixtures/valid/room-exact-boundary.json` (42-decimal base quantity and compacted source above the fixed-point range), `fixtures/valid/unicode.json` (combining/RTL/emoji/escapes/U+2028), `fixtures/valid/compacted-and-extensions.json` (compacted entry, partial, extensions without numbers), `fixtures/valid/near-limit.json` (62,363 bytes valid).

Negative fixtures: malformed syntax/UTF-8/BOM, duplicate JSON keys, unpaired surrogate, JSON-number decimal, noncanonical decimal, duplicate/overlapping IDs, inconsistent day/meal totals, partial without known value, unsupported/malformed versions, wrong format, unknown/credential-like/photo properties, missing field, non-dense/unsorted order, same-unit factor, invalid timestamp/date/zone, move to same date, revision cycle, noncanonical property order and oversize. `fixtures/conflicts/` contains a base plus two independently valid divergent snapshots tested for `entry_conflict`, `delete_edit_conflict`, `move_edit_conflict` and `move_conflict`.

Run:

```sh
node spec/diary-snapshot/validate.mjs
```

The validator reports 59 passed / 0 failed (`fixtures/manifest.json`).

## 16. Intervals.icu integration and unresolved spike questions

The client integration flow, provider field constraints, observed probe results and the complete list of unresolved Intervals.icu service questions are in [INTEGRATION.md](INTEGRATION.md).

Short summary of the observed synthetic probe (2026-12-31, temporary private custom field, no personal data, field removed and value cleared):

- `INPUT_FIELD` with `type: "text"` and code starting uppercase is accepted; the Wellness JSON key equals `content.code`.
- Selected-date GET/PUT round-trips exact Unicode; 100,000 ASCII and 131,072 UTF-8 bytes were accepted without truncation at this probe; absent vs empty string vs `null` are distinguishable (`"n/a"` is our format’s value, not provider semantics).
- Range reads via `/wellness.json?oldest=&newest=` and `/wellness?oldest=&newest=` returned the custom field; the CSV probe returned 422.
- Deleting a custom field leaves an orphan key with `null` in previously written records and rejects later PUTs with 422; `DELETE /wellness/{date}` returned 405.

These are reported synthetic observations on one account, not a provider contract; they have not been independently repeated in this specification review. Unresolved questions are listed in [INTEGRATION.md](INTEGRATION.md): documented size/request limits, field identity/collision, role/OAuth/Montis visibility, locked days, concurrency/partial update guarantees, field lifecycle/cleanup, range-read pagination/field filtering and rate/size error behavior.

## 17. Rationale and rejected alternatives

- **Decimal strings, not JSON numbers:** avoids IEEE-754/JSON-parser precision loss for 36-decimal source values and exact rescaled numbers; enforces one canonical decimal spelling.
- **Source nutrients per reference + portion data, not duplicated consumed values:** matches `Product`/`Portion`/`Item.value()` and allows exact restoration and re-scaling; consumed values and totals are derived by the single normative formula in §6.3–6.4 and validated. Per-entry `nutrient_overrides` handles the one existing consumed-value override.
- **Fixed 19 nutrient keys with unit suffixes:** matches existing `aiNutrientKeys` and avoids a separate unit dictionary or provider-specific nutrient sets. New nutrients require a versioned schema minor/major change rather than silent extensions.
- **Four fixed meals with custom labels:** matches the actual Room/settings model; arbitrary custom meal entities would be speculative and not restorable to the current app.
- **No compression/encryption/base64:** a day fits comfortably inside the budget as minified UTF-8; transport TLS protects the request; compression/encryption would add ambiguity, CPU/memory and key management without a restore benefit.
- **Tombstones with IDs only:** deletion is explicit but deleted content is not retained in the existing model or this privacy-minimized snapshot; moves are reconstructable via paired `moved_to`/`moved_from` records.
- **Opaque revision + parent, not a fake CAS:** honestly reflects the provider API; clients retain their last-confirmed base and perform three-way conflict detection; unresolved conflicts stay pending.
- **Store derived totals despite derivability:** provides fast readers and detects truncated/corrupt or inconsistent snapshots; earning its ~1–2 KiB size by deterministic validation.
- **Strict core + narrow extensions:** rejects malformed/credential-like/photo fields, while allowing namespaced additive data that is preserved across round trips without changing v1.0 semantics.
