# NutriChad

NutriChad is an offline-first food diary for Android 8.0 and later. Log meals on your phone, **send your daily calories and macros to Intervals.icu**, **import completed workouts from Intervals.icu**, and **search FatSecret without leaving the app**. The diary and saved foods work offline; connected services need an internet connection.

[Download the Android builds](https://github.com/papa-promise/NutriChad/releases)

**AI coding agents and developers are welcome.** Open a [bug report or feature request](https://github.com/papa-promise/NutriChad/issues), or pick a [starter issue](https://github.com/papa-promise/NutriChad/issues?q=is%3Aissue+is%3Aopen+label%3A%22good+first+issue%22) and send a focused pull request. A good first task is [History deduplication tests](https://github.com/papa-promise/NutriChad/issues/34). Read [Contributing](../CONTRIBUTING.md) and [the coding-agent guide](../AGENTS.md). Visual contributions follow the [current-screen prototype and approval workflow](../AGENTS.md#visual-changes-baseline-prototype-approval).

## Integrations at a glance

- **NutriChad → Intervals.icu:** Send today's total calories, protein, fat, and carbohydrates to Wellness. Sync from the diary header or leave automatic sync on. Individual foods, photos, and caffeine are not uploaded.
- **Intervals.icu → NutriChad:** Import completed workouts for the selected date and the previous six days. See activity type, duration, and calories burned when available. Edit and confirm how many workout calories to add to that day's calorie target. You can also log a workout manually.
- **Built-in FatSecret search (experimental):** Look up foods by name or barcode in **Add → Search**. Review available serving sizes and nutrition, add the food to your diary, or explicitly save it to **My Foods**. This is a food lookup, not a diary sync.

## What else you can do

- **Food diary:** Browse by date, group foods by meal or use a flat list, and see nutrition totals per food and per meal. Edit the amount, time, meal, or date of an entry; delete or repeat an entry; or copy yesterday's foods.
- **Fast logging:** Reuse saved or pinned foods and recent entries, use **Quick Add** for calories and macros, or add several foods before saving. Attach an optional photo from the camera or a file.
- **Flexible portions:** Enter nutrition for a reference amount, such as 100 g, then set the amount you ate. Calories, macros, caffeine, and other nutrients scale to that amount without changing the saved food.
- **Goals and statistics:** Set a calorie target and macro goals in grams, pounds, or percentages. See what's left for the day, the last meal time, and totals and averages for a custom date range.
- **Caffeine tracker:** On days with logged caffeine, see estimated caffeine remaining in mg and the local time it should reach your target, or a checkmark when already at or below it. The default target is 30 mg and the default half-life is 5 hours; both are adjustable.
- **Export and backup:** Share a day's diary as TXT, JSON, or PNG. Export or restore a full ZIP backup with photos, manage storage, or compact older entries into daily totals.
- **Themes:** Use AMOLED or Gruvbox, or import a custom JSON theme and preview it before applying.

## Language

NutriChad follows your Android language preferences. English and Russian are supported, with English as the fallback. On Android 13 and later, open Settings → Apps → NutriChad → Language to set an independent preference or return to the system default.

## Log a meal

1. Select a weekday or tap the month to open the calendar.
2. Choose **Add → Food / macros**. Enter the nutrition reference amount and the amount eaten in the same unit. Calories alone are enough. Use **Photo** to choose an image.
3. Tap **Add to list**. Tap a quantity to add another serving or a draft row to edit it. **Done** saves the entire batch. An asterisk marks incomplete nutrition totals.
4. Open **⋯ → Export ZIP** to make a backup. The unencrypted archive includes the full diary. Store it privately and verify that it restores on another device before deleting any data. Import shows a preview. Confirming replaces matching IDs and settings, honors recorded deletions and retains unmatched entries.
5. Under **⋯ → Theme**, preview a built-in palette or [import a custom JSON theme](../themes/README.md). Restoring a backup keeps your current theme.

## Build and test

Install JDK 17, Android SDK Platform 35 and Build Tools 35.0.0. Set ANDROID_HOME or specify sdk.dir in local.properties.

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
./gradlew connectedDebugAndroidTest
./gradlew assembleStaging
```

Find the debug APK at `app/build/outputs/apk/debug/app-debug.apk`. Debug uses the separate app ID app.nutrichad.debug to isolate device tests. The staging variant uses release settings and a local debug signing key. Run device tests on a dedicated emulator with an empty diary.

To include the synthetic five-year load test, add `-Pandroid.testInstrumentationRunnerArguments.load=true` to the connected test command. Read timings with `adb logcat -s NutriBenchmark:I`. The test measures Room reads and indexed local searches separately from rendering.

The optional release signing directory is set via `NUTRICHAD_SIGNING_DIR`. It must contain a PKCS12 release.p12 with alias nutrichad and a private password file named password. A distribution APK signed with this key cannot update an installation signed with the staging key. Keep staging for in-place alpha upgrades.

## Goals and integrations

Open **⋯** to enter daily targets for calories, protein, fat and carbohydrates. Enter macros in grams, pounds, or as percentages of the calorie target. Each goal is optional. Clear its field and save to disable it.

On the diary card, switch between **kcal / g** and **%**. Each percentage compares the consumed amount with its own daily target. Percentages can exceed 100%. A dash means the target or amount is unknown. An asterisk marks a partial sum. Confirmed workouts adjust only the calorie target. The diary saves your display mode and goals in the backup.

**Integrations** uses the day selected in the diary. Connect an Intervals.icu account with an API key from [Settings](https://intervals.icu/settings). Keys are encrypted with Android Keystore and excluded from backups. Loading completed activities is separate from sending nutrition. Choose a workout percentage in settings. The initial value is zero. Each completed activity gets a suggested adjustment that you can edit and confirm. Subsequent imports keep the confirmed amount, including zero.

### Sync today with Intervals.icu

After connecting, **Sync today** appears on the diary and in Integrations. It always reads the phone’s local date, including while you browse another day. Automatic sync is enabled by default. Turn it off under Integrations to use only the button. The app schedules a network job on launch, connection and after committed diary changes. Android may defer background work. On retry it reads today again and never backfills yesterday.

Each of kcalConsumed, protein, fatTotal and carbohydrates is summed independently. If only some entries contain a value, their known subtotal is sent. Expand the sync result to see each field. An asterisk marks partial sums in NutriChad. Intervals.icu receives the numbers without this marker. A completely unknown field is never sent as zero. A previously sent value with no remaining source data is cleared only if the server still matches the last value written by NutriChad. A locked day or conflicting field is skipped. A second check limits concurrent edits, but a change can still race the final write. Disconnecting removes credentials and receipts. Imported activities remain in the diary. Workouts use the selected date and are independent of today’s nutrition upload.

### FatSecret search (experimental)

NutriChad is independent of FatSecret.

In Integrations → FatSecret, select Direct and sign in with your own FatSecret credentials. If you have an existing installation ID from the mobile adapter, enter the 22-character fid from device.json. Otherwise the app generates a local ID that the service may reject. Login, food search and barcode lookup were tested with a live test account on Android 14. The unofficial API can change without notice. The [private HTTPS proxy](../proxy/README.md) remains available for Platform users.

In Add → Search, enter a food name or scan a barcode, then wait for results. Connected search sends text and scans automatically. Turn off automatic search in Integrations to send only by button. Local results come first. Open Details for available portions and nutrients. In Direct mode, tap a result with nutrition data, review the serving and set the amount eaten. Choose Add to list → Done to log the food. Save locally adds it to My Foods without logging it. Confirmed cards and entries are available offline and included in backups. The Platform proxy remains read-only. The password is used for login only. Disconnect clears the encrypted local session. The app does not synchronize your diary with FatSecret.

## Offline tools

Tap a diary entry to change its amount, time, date, or meal. Use **Meals** to set meal times. Search accepts barcodes, transliteration and alternative keyboard layouts. Camera scanning uses ZXing locally. Save a food independently, pin it for quick access or copy yesterday’s entries into a draft. Check conversion factors when switching units.

**Workouts** on the diary screen lists the seven days ending on the selected date. Add a manual workout offline or tap **Load 7 days from Intervals.icu** after connecting. Connecting alone does not download activities. Link a manual record to its imported counterpart to avoid counting the adjustment twice.

Statistics includes custom date ranges and presets for 7, 30, 90 and 365 days. The mean counts days with a known value for the selected nutrient. An asterisk flags incomplete data. Sharing a day sends TXT, JSON, or PNG to the app you choose. Storage tools can remove photos, days and unused foods. COMPACT replaces each selected day with one total. Back up first. Importing the original entries afterwards adds them alongside the totals because the IDs differ. This can double the totals.

See [architecture decisions](../ADR.md).

## Supporters

I'll credit contributors here for useful issues and pull requests. Thanks for helping make NutriChad better!

- [@vermilionjack](https://github.com/vermilionjack) suggested preserving FatSecret search results when returning from the food editor ([issue #61](https://github.com/papa-promise/NutriChad/issues/61), [implemented in PR #64](https://github.com/papa-promise/NutriChad/pull/64)).

## Publish an Android alpha

After merging the intended changes, make a **standalone commit to `main`** that changes only the `versionName` and `versionCode` literals in `app/build.gradle.kts`. Increase `versionCode`, and use the exact commit subject `Release Android vX.Y.Z-alpha.N (code C)` with the matching version and code. That commit is the explicit request. A normal push or pull request never publishes an APK.

The `Android` push CI must succeed for that exact commit. The release workflow then builds without secrets, signs on a separate runner in the existing main-only `apk-signing` environment, and publishes a prerelease with the checked APK using the repository-scoped Actions token. The publish job has no signing secrets. If `main` moved, the request does not match the two version literals, CI failed, or the tag or release already exists, publication stops. Keep `main` unchanged until publication finishes; inspect workflow output before retrying or cleaning an incomplete draft. Never overwrite an existing published asset.

For a signing-only check, the existing manual `Sign Android release APK` workflow still creates a verified artifact but does not publish. No personal token, browser session, or Mac is needed for the explicit-request path.
