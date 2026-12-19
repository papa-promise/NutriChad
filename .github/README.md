# NutriChad

NutriChad is an offline food diary for Android 8.0 and later. Entries and photo thumbnails stay on your device. The app requests no network access.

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

Find the debug APK at `app/build/outputs/apk/debug/app-debug.apk`. The staging variant uses release settings and a local debug signing key. Run device tests on a dedicated emulator with an empty diary.

## Scope

Search uses local foods. Barcode scanning, external providers, workouts, goals, grouping, COMPACT and archive merging are planned for later stages. When changing between grams and milliliters, enter the new reference amount and nutrition values manually. See [architecture decisions](../ADR.md).
