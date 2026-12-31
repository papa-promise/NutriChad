# Integration guide and Intervals.icu service-spike notes

This guide is for future Android, web and other clients that read or write `nutrichad.diary-day` (schema `1.0`) in the dedicated Intervals.icu Wellness TEXT field. It does not implement synchronization, UI, Room migrations, network clients or backend services.

## 1. Provider field setup and identity

The proposed field is a dedicated, account-scoped **custom Wellness input field of type `text`**, with a code such as `NutriChadData` (the actual code must be verified before use). Do not reuse `kcalConsumed`, `protein`, `fatTotal` or `carbohydrates`; those are the existing rounded summary fields.

1. Discover the athlete/account identity from the authenticated Intervals.icu session/API (the account profile id) and the account’s custom items (`GET /api/v1/athlete/0/custom-item`). Never read or copy a key/credential into the payload.
2. Provision or verify the field out of band/with an explicit user action. The synthetic probe created an `INPUT_FIELD` with `visibility: "PRIVATE"` and content `{ "code": "NutriChadSpike", "type": "text", "aggregate": "MAX" }` using `POST /api/v1/athlete/0/custom-item` (see §3). Custom field codes/names must start with an uppercase letter; the observed code pattern is `[A-Z][A-Za-z0-9]+` (from third-party reference, not official docs).
3. Verify the actual field definition’s code/name, `type == "text"`, visibility and identity (custom-item ID and code) before use. Fail closed on duplicate/colliding definitions, wrong type, foreign/unrecognized fields, or account mismatch. Do not silently create, adopt or delete unrelated field definitions.
4. Build `mirror` from the verified `(provider="intervals.icu", account_id, field_code)`. A snapshot whose mirror does not match the currently authenticated account/field MUST be rejected. Never import another account’s snapshot or upload a previous account’s pending diary after reconnecting as a different athlete.
5. One installation should upload a given account’s diary; other installations can download. Do not claim enforced multi-writer protection: the documented Wellness PUT is not compare-and-swap.

The existing summary sync continues unchanged: it updates only owned summary fields and reports conflicts. The diary snapshot is stored in the dedicated field only. If the remote snapshot totals and the remote summary totals disagree, report a remote totals conflict; do not silently rewrite either to make them match.

## 2. Client flow

### 2.1 Encoding/upload

1. **Select one authoritative day.** Use the local diary date (`date`), not a timestamp date. Include all active entries for that day in the chosen stable order; include tombstones maintained locally for deletions/moves.
2. **Build entry snapshots** from the same source records as the app totals. Map fields per [MAPPING.md](MAPPING.md). Preserve exact source nutrients, quantity/unit, reference serving, conversion factor/base quantity, overrides and partial flags. Do not use rounded AI/TXT/PNG exports as input.
3. **Derive totals** for day and all five meal groups using SPEC §6.3–6.4 and exact decimal arithmetic. Do not copy the rounded 4-field Wellness summary into snapshot totals.
4. **Canonicalize** with SPEC §9.1: minified UTF-8, fixed key/array order, canonical decimal strings, canonical timestamps, canonical escaping, no trailing newline.
5. **Validate** against `nutrichad-diary-day.schema.json` and the semantic invariants (run `validate.mjs` logic or an equivalent implementation). Check UTF-8 bytes ≤65,536 and the escaped provider request size; reject with `payload_too_large`/`payload_escaped_too_large` if over. Never truncate, split a day across fields, drop entries, or erase the last confirmed snapshot.
6. **Read before write** when the provider permits: read the day, verify `date` equals the Wellness date and `mirror` is ours, compare the remote revision/canonical content to the last confirmed base, and resolve/stage conflicts. Recheck account, local revision and remote revision immediately before PUT.
7. **PUT only the owned field** (`{ "<field_code>": "<canonical JSON string>" }`) via `PUT /api/v1/athlete/0/wellness/{date}`. Do not write unrelated Wellness fields.
8. **Read back and confirm** the exact stored value/field. Only after confirmation persist the new revision as last confirmed and clear pending status. A sent-but-unconfirmed write is not a success; keep it retryable. A failed/pending snapshot MUST NOT delete the last confirmed snapshot. Confirm the selected day’s read-back; verify missing days/fields are not treated as deletion.
9. **Persist pending state** (date, revision, account/mirror, last-confirmed base) across restarts. Do not replay stale work automatically after a switch toggle is re-enabled or after reconnecting as another account.

### 2.2 Decoding/restore

1. **Strict parse:** decode UTF-8 with fatal errors; reject BOM, invalid JSON, duplicate object keys and unpaired surrogates. Run the schema plus all semantic invariants; never restore a partial/malformed document.
2. **Version gate:** require `format == "nutrichad.diary-day"` and a supported `schema_version`. Reject unsupported newer schemas/minors; skip and report, preserving the remote value. Migrate only fixture-backed older schemas locally on read; do not rewrite historical Wellness values automatically.
3. **Bind identity:** verify `mirror` matches the authenticated account and verified field; verify `date` matches the Wellness record date. Mismatch is foreign/unrecognized data: fail closed.
4. **Stage then commit:** decode entries/tombstones into staged records; validate totals from entries; commit to Room only after the whole snapshot and conflict plan are accepted. Treat every string as untrusted data; preserve exact strings for round-trip and escape on display; never execute or interpret names/units/extensions.
5. **Apply idempotently by logical entry ID:** repeated imports of the same snapshot must not duplicate entries. A tombstone marks explicit deletion/move; absence of an entry/day is never deletion. Never replace the whole local diary with the day snapshot.
6. **Merge/conflicts:** use the last-confirmed base and SPEC §8.3. Independent entry changes merge; identical changes agree; same-entry divergence (including delete-vs-edit and move-vs-edit/move), incompatible relative reorder, different meal labels or extension namespace changes stay pending until user resolution. An ID missing without a tombstone is not a deletion. Read source and destination dates for moves; a half-landed move is pending. Same-total edits still count as changes.
7. **Local commit + revision:** update local per-day revision only when local diary content changes. Preserve tombstones in local storage (current app needs new bookkeeping; see MAPPING.md). Keep summary-field sync/ownership separate.

### 2.3 Error taxonomy

| Category | Codes | Required handling |
|---|---|---|
| Parse/encoding | `invalid_utf8`, `parse_invalid`, `duplicate_json_key`, `unpaired_surrogate`, schema errors | Reject whole snapshot; no Room writes; log date/category only. |
| Version/format | `unsupported_format`, `malformed_version`, `unsupported_newer_schema`, `unsupported_older_schema` | Skip and report; never overwrite remote; migrate only known older versions with fixtures. |
| Semantic | `totals_mismatch`, `duplicate_entry_id`, `entry_tombstone_id_overlap`, `order_not_dense`, `partial_without_known_value`, `same_unit_factor_not_one`, `timestamp_invalid`, `zone_invalid`, `forbidden_extension_key`, etc. (SPEC §12) | Reject; no partial restore. |
| Size | `payload_too_large`, `payload_escaped_too_large` | Reject before PUT; keep last confirmed; no truncation/split/day deletion; report date/category. |
| Integration binding | mirror/date mismatch, foreign/unrecognized/duplicate field | Fail closed; do not write or adopt. |
| Conflict | `entry_conflict`, `delete_edit_conflict`, `move_edit_conflict`, `move_conflict`, `entry_order_conflict`, `meal_name_conflict`, `extension_conflict`, `missing_deletion_marker`, `scope_conflict`, incomplete move, `revision_content_mismatch` | Stage and leave pending for user resolution; do not clobber or duplicate. |
| Remote summary conflict | snapshot totals vs `kcalConsumed`/macros | Report conflict; retain summary ownership guards; do not silently align. |

## 3. Intervals.icu service probe (synthetic, 2026-12-31)

In a reported synthetic service probe, a temporary `PRIVATE` custom `INPUT_FIELD` with `content: { "code": "NutriChadSpike", "type": "text", "aggregate": "MAX" }` was created through the public API on the authorized test account and removed afterwards. The probe used synthetic field values and did not include personal diary entries or credentials in its report. These observations were not re-executed during the schema review. Only `2031-01-01` was used as a synthetic date.

Observed through the public API:

- **Field creation:** `POST /api/v1/athlete/0/custom-item` returned 200; the custom field key in Wellness JSON equals `content.code` (`NutriChadSpike`). A text type was accepted.
- **Selected day:** `GET`/`PUT /api/v1/athlete/0/wellness/{date}` works; `PUT { "NutriChadSpike": "hello" }` persisted and `GET` returned `"hello"`. The PUT body contained only the test field key.
- **Absent/empty/null:** before the field was created the key was absent from the Wellness object. After creation, `PUT ""` read back as key present with `""`; `PUT null` read back as key present with `null`. Deleting the custom field did not remove the key from a previously written record; after clearing to `null` and deleting the field, the record still had the orphan key with `null`. A later `PUT` to the deleted field returned 422; `DELETE /wellness/{date}` returned 405.
- **Unicode:** a 52-UTF-16-code-unit string containing combining marks, Arabic/RTL marks, Devanagari, CJK, a ZWJ emoji sequence, quotes, backslash, U+2028 and Cyrillic round-tripped exactly through PUT/GET.
- **Size:** 100,000 ASCII characters; 32,768 × `é` (65,536 UTF-8 bytes); and 65,536 × `é` (131,072 UTF-8 bytes) all returned PUT 200 and GET exact, with no truncation. No documented maximum for a Wellness text field value/request was found in the OpenAPI document; the format therefore defines its own 64 KiB UTF-8 client budget (SPEC §9.2) and requires the escaped request-size check. These observations are **not** a provider size contract.
- **Range read:** `GET /api/v1/athlete/0/wellness.json?oldest={date}&newest={date}` and `GET /api/v1/athlete/0/wellness?oldest={date}&newest={date}` returned the custom field value. `GET /api/v1/athlete/0/wellness.csv?...&cols=id,NutriChadSpike` returned 422 in the probe (not investigated further).
- **Cleanup:** the temporary custom item was deleted (`DELETE /api/v1/athlete/0/custom-item/{id}` 200; temporary field no longer listed). The synthetic test string was cleared to `null`; the provider left an orphan null key on the synthetic date record. No secrets or personal diary data were included.

### Unresolved questions requiring an Intervals.icu service spike

1. **Field definition contract:** official supported way to provision a text Wellness field (API `custom-item` vs web UI), exact custom-item identity fields, code/name regex and starting-capital rule, whether code uniqueness is per athlete/global, duplicate/collision detection, and whether the app may create fields or must require user provisioning. Also confirm required `aggregate` value/behavior for `text`.
2. **Size and request limits:** documented (not merely observed) server/field/request limits for custom text values, escaping/expansion behavior, response to oversize (truncate? 413/422?), 429/5xx/retry semantics, and whether readback can be relied on to detect truncation. Confirm future-proof behavior at and above the 64 KiB snapshot budget.
3. **Role visibility/access:** whether an owner-only/private custom field is returned by owner API, OAuth apps, Montis and the intended ChatGPT/full-position reader path; field visibility/authorization rules; whether reads can be restricted while another app can still read; any truncation/normalization/escaping differences through those readers.
4. **Range reads and filtering:** exact range endpoint/formats (`wellness.json` vs `wellness` vs `.csv`), pagination/limits, `fields`/`cols` filter behavior, selected-day vs range consistency, and behavior for dates with absent vs empty vs null fields.
5. **Locked/edited days:** how locked Wellness days, manual edits and provider-owned values respond to a PUT of this field; whether partial-field PUT is guaranteed for unrelated fields; whether a second read after PUT sees our value immediately (read-after-write consistency).
6. **Concurrency/ownership:** confirm there is no conditional write/ETag/If-Match; test concurrent writers and partial-field merge behavior; confirm the only reliable strategy is one writer plus read/recheck/readback/conflict staging, and how to clearly report races.
7. **Field lifecycle/cleanup:** behavior of updating/deleting/recreating the custom field, clearing a value (null/empty/absent), orphan keys after field deletion, deleting a Wellness record/day, re-provisioning with the same code, and what API/permissions are needed for cleanup. Confirm whether an orphan key can ever be removed.
8. **OAuth/public rollout:** approved OAuth/PKCE scopes for the custom field, smallest scopes, consent wording, whether public clients can read/write only their athlete, and provider policy for storing diary text in Wellness.
9. **Full-position visibility:** verify the complete, untruncated JSON is visible via the intended Montis/ChatGPT path and that line separators/U+2028/U+2029/long Unicode survive all layers.
10. **Logging/redaction:** confirm the provider does not echo field values/credentials into logs or error responses unexpectedly, and define what date/error-category reporting is safe.

## 4. References inspected

- Intervals.icu API OpenAPI document: <https://intervals.icu/api/v1/docs> (Wellness GET/PUT `/api/v1/athlete/{id}/wellness/{date}`, range GET `/api/v1/athlete/{id}/wellness{ext}`, Wellness/ CustomItem schemas; no custom text-size limit documented).
- Intervals.icu API terms: <https://www.intervals.icu/api-terms/>
- Custom Wellness fields announcement/thread: <https://forum.intervals.icu/t/custom-wellness-fields/23188> (custom field naming starts with a capital letter; custom fields updated through API like default ones; select/text field discussion).
- Wellness Fields how-to thread: <https://forum.intervals.icu/t/wellness-fields-how-tos/122844>
- Server-side data model thread: <https://forum.intervals.icu/t/server-side-data-model-for-scripts/25781>
- Third-party custom-item content reference: <https://github.com/hhopke/intervals-icu-mcp/blob/main/src/intervals_icu_mcp/custom_item_schemas.py> (observed `INPUT_FIELD` content shape; unofficial).
