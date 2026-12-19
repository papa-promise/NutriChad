# NutriChad

NutriChad is an offline food diary for Android 8.0 and later. Entries and photo thumbnails stay on your device. The diary works offline. Optional integrations use the network only when you request them.

[Download the Android builds](https://github.com/papa-promise/NutriChad/releases)

## Language

NutriChad follows your Android language preferences. English and Russian are supported, with English as the fallback. On Android 13 and later, open Settings → Apps → NutriChad → Language to set an independent preference or return to the system default.

## Log a meal

1. Select a weekday or tap the month to open the calendar.
2. Choose **Add → Food / macros**. Enter the nutrition reference amount and the amount eaten in the same unit. Calories alone are enough. Use **Photo** to choose an image.
3. Tap **Add to list**. Tap a quantity to add another serving or a draft row to edit it. **Done** saves the entire batch. An asterisk marks incomplete nutrition totals.
4. Open **⋯ → Export ZIP** to make a backup. The unencrypted archive includes the full diary. Store it privately and verify that it restores on another device before deleting any data. Import currently requires an empty database.
5. Under **⋯ → Theme**, preview a built-in palette or [import a custom JSON theme](../themes/README.md). Restoring a backup keeps your current theme.

## Build and test

Install JDK 17, Android SDK Platform 35 and Build Tools 35.0.0. Set ANDROID_HOME or specify sdk.dir in local.properties.

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
./gradlew connectedDebugAndroidTest
./gradlew assembleStaging
```

Find the debug APK at `app/build/outputs/apk/debug/app-debug.apk`. Debug uses the separate app ID app.nutrichad.debug to isolate device tests. The staging variant uses release settings and a local debug signing key. Run device tests on a dedicated emulator with an empty diary.

## Goals and integrations

Open **⋯** to enter daily targets for calories, protein, fat and carbohydrates. Enter macros in grams. Each goal is optional. Clear its field and save to disable it.

On the diary card, switch between **kcal / g** and **%**. Each percentage compares the consumed amount with its own daily target. Percentages can exceed 100%. A dash means the target or amount is unknown. An asterisk marks a partial sum. Confirmed workouts adjust only the calorie target. The diary saves your display mode and goals in the backup.

**Integrations** uses the day selected in the diary. Connect an Intervals.icu account with an API key from [Settings](https://intervals.icu/settings). Keys are encrypted with Android Keystore and excluded from backups. Loading completed activities is separate from sending nutrition. Choose a workout percentage in settings. The initial value is zero. Each completed activity gets a suggested adjustment that you can edit and confirm. Subsequent imports keep the confirmed amount, including zero.

Choose **Review Wellness changes** to see proposed values, conflicts and incomplete fields. Sending requires a separate confirmation and a second check of remote values. NutriChad sends only complete daily totals, skips conflicting fields and leaves unrelated metrics untouched. A local receipt records previously written values. A concurrent change between reading and writing can still race the update. Disconnecting removes credentials and receipts. Imported activities remain in the diary.

Optional FatSecret results are read-only and require a [private search adapter](../proxy/README.md). NutriChad is independent of FatSecret.

## Scope

Barcode scanning, grouping, COMPACT and archive merging are planned for later stages. When changing between grams and milliliters, enter the new reference amount and nutrition values manually. See [architecture decisions](../ADR.md).
