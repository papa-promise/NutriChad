# NutriChad architecture decisions

## 001 · Nutrition and time

The database stores six decimal places. Quantities and nutrition values are nonnegative and below 100,000,000. Reference amounts and servings must be positive. Conversion factors use millionths, with a factor of one for identical units. Division uses BigDecimal with extra precision. Display values use HALF_UP rounding. Unknown nutrients remain null.

Each batch retains its diary date independently of its confirmation time. The timestamp includes the original time zone, offset and ISO 8601 representation. A position field preserves item order. The batch ID serves as the primary key to prevent duplicate writes.

## 002 · Storage and recovery

A single Room database stores normalized search names, dates, references and ordering in indexed columns. Snapshots use JSON. Temporary JPEGs live in the cache. Confirmed JPEGs are keyed by SHA-256 in Media and limited to 512 KiB each. Import previews a merge against the current snapshot. A changed snapshot invalidates confirmation. The private staged archive is read again inside a SQLite transaction, so images and records roll back together. Matching IDs take the incoming values after confirmation. Deletion markers take precedence. COMPACT generates new IDs without marking source entries as deleted.

ZIP v1 contains nutrichad.json and photos/<sha256>.jpg. The Archive class defines the manifest. Export validates the archive before copying it to the selected document. Limits are 64 MiB for JSON, 512 MiB of expanded data and 20,000 attachments. Images are read individually. The manifest is parsed in memory, so large imports still need testing on low-memory devices. Restored themes become available without changing the active selection.

## 003 · User interface

Native Compose screens share one Activity. Saved State stores the serialized draft and image IDs. Android handles photo and document selection. The app resolves palettes from local JSON. Previews use independent state and never write to Room.

Android string resources provide English and Russian translations. Android selects the language according to device or per-app preferences. Display units are localized independently of the stable unit identifiers in v1 backups.

## 004 · Intervals.icu and daily goals

A manual sync reads completed activities for the selected local day. The activities endpoint is separate from the planning calendar. Entries without an ID, a matching local date or a positive duration are skipped. The external ID is the merge key for this single workout provider. Each activity stores a confirmed adjustment independently of its reported expenditure. A zero adjustment can be confirmed explicitly. Goals and workouts travel with the diary archive.

Nutrition uses actual item snapshots and excludes goal adjustments. A field must be known for every item to qualify for upload. Calories are rounded once to whole kcal and macros to two decimal places. A preview compares the current Wellness record against local receipts. After confirmation a second read restricts the PUT to previously approved fields whose values have stayed unchanged. The service does not provide an atomic compare-and-set in the documented endpoint. The app never clears a remote field when local data becomes incomplete or is deleted.

Credentials and receipts are encrypted using Android Keystore and kept outside the diary archive. Disconnecting deletes them. See the [API schema](https://intervals.icu/api/v1/docs) and [partial update example](https://forum.intervals.icu/t/api-access-to-intervals-icu/609/34).

## Offline features in 0.3

Optional JSON fields keep older archives readable. The local operation journal uses a separate preference row and stays out of exports. Room tables are unchanged. Extra nutrient values use the same fixed scale as the original macros. Compacted sums retain decimal precision and incomplete flags.

The diary offers explicit seven-day workout loading to cover local date changes without background access. Both manual and imported workouts use the same local model. FoodLookup and WorkoutSource separate the two read paths from credential storage and Wellness writes. ZXing runs locally on AOSP.

## 0.3.1 · FatSecret mobile search

The owner requested native integration of fatsecret-mobile-adapter 0.1.0. Use its Android login, search and barcode JSON contracts in Kotlin. Keep existing HTTPS proxy connections compatible. Only user-initiated lookups send search text or a barcode. Keep remote rows in memory for reference. No journal upload, remote account edits or copying nutrition into persistent records.

The adapter accepts a configured installation ID. NutriChad accepts the owner's fid from device.json or generates a local candidate. It does not register with another app's Firebase project. Server acceptance of a local ID and live response field names remain unverified. Only session fields are encrypted with the existing Android Keystore vault. Disconnect removes the local session. The unofficial endpoint can change independently of the Platform API.

## 0.3.2 · Mobile lookup verification

A test account accepted a locally generated installation ID on AOSP 14. Cyrillic queries use the Russian market even on an English device. Search returns recipes with per-portion values. Display them against the supplied serving size or gram weight, without rescaling to 100 g. A barcode response contains a nullable food ID. Resolve a positive ID against the fixed HTTPS recipe endpoint and read only direct XML fields. No live credentials or response fixtures are included.

## 0.3.3 · Confirmed diary entries

Direct mobile search now opens a proposed local food in the portion editor. A user can correct the food and confirm it for the local diary or save a card. Search lists and raw replies are not persisted. The confirmed name, serving, nutrients and optional barcode are part of the local food and archive. The private Platform proxy remains display-only under its storage rules. Applicability of separate storage permissions to the unofficial mobile interface has not been verified.

Use the supplied gram weight first, then an unambiguous mass or volume label. Otherwise use one serving. Retain up to six decimal places and missing nutrients when calculating totals. Reuse an identical local card when possible.

## 0.4.0 · Today-only nutrition synchronization

The owner requested automatic and manual sync of today's totals. The local calendar date from Diary.today determines the destination. A network-constrained JobScheduler job reads current Room data on execution. No historical payload is queued. A manual request uses the same serialized provider. The API supports daily calories and three macronutrients. Hydration volume cannot be inferred from food volume. Do not write other wellness fields. A changed value is eligible for clearing only if the previous server receipt still matches it. Verify the date and local totals again before sending. A server edit after the last GET may still race a PUT.

## 0.4.0 · Lookup, reporting and storage

Debounce connected text search, keep scans immediate and provide a manual mode. Details can add gram-based portions, extra nutrients and an optional HTTPS thumbnail from a restricted host. External thumbnails stay in memory. The report queries the selected date interval in one join. Only recorded days with available values contribute to a metric's mean. A normalized search index and an invalidated catalog cache avoid repeated transliteration and full catalog decoding on day changes.

Keep Room transactions for publication and fingerprint the private ZIP before preview and again before publication. This detects a replaced file. A separate generation switch is still outstanding. Preserve staging signature compatibility for alpha updates. Keep the independent distribution key outside the repository.

## 0.4.1 · Missing macros and search latency

After the owner reported missing macros, use the same sum of known entries as the diary for each field. This changes the earlier completeness rule. Unknowns stay unknown, explicit zeros count, and the partial marker survives COMPACT in NutriChad. Wellness receives numeric totals only. Retain the local-date check, conditional clearing of owned fields, concurrent-edit checks and independent field conflicts. Verify missing acknowledgements by reading the same day again.

Open Search without eagerly loading past meals or indexing every product. Load history only on its own tab. Cache the ordered catalog and lazy search index per immutable catalog and draft changes, and filter on a background dispatcher. Measure the large-catalog screen separately on an empty test emulator with connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.nutrichad.SearchOpenTest -Pandroid.testInstrumentationRunnerArguments.searchOpen=true.

## 0.4.2 · Diary and lookup

Use one compact table at 320×640 mdpi with default font scaling. Ordinary names have a second line for dose and time. Longer names wrap. The date opens the calendar, and day actions and document exports share the overflow menu. The latest entry uses the store's time order, including edits. A document picker retains its original diary date across activity recreation.

A local revision token changes inside the Room transaction for each affected date. An upload clears that date's previous success first, then records the captured revision only after a successful conflict-free result and a final date and revision check. The token stays out of archives. Historical receipts are display-only. Changing the Intervals connection clears them.

Keep macro targets in the archive's fixed-point grams. Display conversions never feed back into storage on unit switches. Absolute macro edits calculate whole kcal when all three targets exist. Share edits use the base energy goal. Confirmed workout allowances are separate, date-specific additions to the energy target. Preserve explicit zeroes. The activities parser accepts decimal calorie fields and rounds once to whole kcal.

Debounce typed queries for 350 ms, serialize in-flight lookups on the search screen, and ignore results after cancellation. The Platform proxy accepts a single page of up to 15 descriptions and queries up to 120 characters. No authentication changes.

## 0.4.3 · Diary actions and remote search

The diary keeps eight ordinary rows on a 320×640 mdpi display. Add opens food first and preserves the draft across workout navigation. Each entry menu duplicates its snapshot or confirms deletion by entry ID. Macro colors come from the theme's energy, protein, fat and carbs roles.

Automatic FatSecret search waits for 900 ms of inactivity. Local matches, explicit retries and pagination do not wait. Clearing the query cancels pending work. A mutex serializes remote searches while the screen remains open.

## 0.4.4 · Day sharing and barcode lookup

TXT and JSON use selectable, read-only previews and copy the original unstyled content. The PNG includes every entry for the selected date, sorted by local time. Product names wrap before height calculation. Render 2048-pixel strips for long lists and stream them into a single PNG to bound bitmap memory. Only the image sharing action writes a temporary file in the private share directory.

The Platform proxy uses a separate barcode endpoint with scoped credentials. Keep text search on its original basic token. For 13-digit codes beginning with 46, try the RU catalog even on an English device. This is a market heuristic for the reported lookup, not proof of country of sale. A real lookup still requires provider access.
