# NutriChad per-day diary snapshot format (v1.0)

Specification-only package for the versioned JSON format proposed in [NutriChad issue #98](https://github.com/papa-promise/NutriChad/issues/98) (idea proposed by @vermilionjack). It defines a complete per-day diary snapshot for a dedicated account-scoped Intervals.icu Wellness TEXT field (proposed `NutriChadData`).

- **Format identifier:** `nutrichad.diary-day`
- **Schema version:** `1.0`
- **Schema standard:** JSON Schema Draft 2020-12
- **Status:** specification, schema, examples, fixtures and validator only. No Android/web synchronization, UI, database migration, network client, backend service, upstream PR or release is included.
- **Branch:** `docs/diary-json-format-v1`

## Files

| Path | Purpose |
|---|---|
| [`SPEC.md`](SPEC.md) | Normative detailed specification: fields, types, units, required/optional status, states and totals, dates/timezones, tombstones/moves, revisions/conflicts, canonical serialization/size, compatibility, security, invariants, rationale. |
| [`nutrichad-diary-day.schema.json`](nutrichad-diary-day.schema.json) | Versioned Draft 2020-12 JSON Schema. |
| [`MAPPING.md`](MAPPING.md) | Mapping from existing Room/Archive/AI/export storage to the schema and back, plus information that cannot be restored exactly. |
| [`INTEGRATION.md`](INTEGRATION.md) | Concise future Android/web client integration guide, error taxonomy, observed synthetic Intervals.icu probe results and unresolved service-spike questions. |
| [`examples/`](examples/) | Seven complete canonical minified JSON examples: normal day, custom meals, unknown/omitted/n-a/partial nutrients, timezone/cross-midnight, deletion+move source and destination, empty intentional day. |
| [`fixtures/`](fixtures/) | Valid/invalid fixtures, conflicting snapshot triple, and `manifest.json` with expected results. |
| [`validate.mjs`](validate.mjs) | Dependency-free Node/Bun validator for the Draft 2020-12 subset, strict JSON/UTF-8, semantic invariants, totals derivation, canonical serialization and size. |

## Validation

```sh
node spec/diary-snapshot/validate.mjs
```

Expected result: **59 passed, 0 failed**. The shipped validator checks:

- strict UTF-8 / JSON parsing (BOM, duplicate keys and unpaired surrogates rejected);
- Draft 2020-12 schema structure;
- version/format compatibility;
- real dates/timestamps/zones;
- ID uniqueness/overlap, meal definitions, dense/sorted order;
- positive bounds, same-unit factor, redundant `base_quantity`, partial-without-known;
- exact re-derivation of day and all five meal totals;
- canonical minified serialization equality and the 64 KiB UTF-8 budget (plus escaped request-size bound);
- three-way conflict detection fixtures (`entry_conflict`, `delete_edit_conflict`, `move_edit_conflict`, `move_conflict`, meal names, relative order, extensions, missing deletion markers, revision and mirror binding).

Independent check with Ajv 8.20.0 (`ajv/dist/2020.js`, `strict: true`): the schema compiles against Draft 2020-12 and accepts all 20 positive examples/fixtures. Of 33 negative fixtures, three fail strict decoding/parsing, ten fail structural schema checks and twenty require the reference validator’s parser, semantic or canonical checks. See `SPEC.md` §12.

The 64 KiB budget is a client/format policy derived with fixture headroom (valid near-limit fixture 62,363 bytes; oversize 68,803 bytes), not a claim about Intervals.icu’s undocumented server limit. See `INTEGRATION.md` for the real-provider probe and unresolved questions.

## Scope guards

- This is a restore snapshot, not the rounded human/AI export and not the full ZIP backup.
- No photos, food-card/catalog identity, provider payloads, settings, credentials or account secrets are stored. `mirror.account_id` is the minimal non-secret account-scoped identifier required for binding.
- No claims of atomic multi-writer consistency: Intervals.icu has no documented conditional write; clients retain a last-confirmed base and stage conflicts.
- All imported strings are untrusted data; no implementation or synchronization is provided here.
