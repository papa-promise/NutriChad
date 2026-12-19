# NutriChad architecture decisions

## 001 · Nutrition and time

The database stores six decimal places. Quantities and nutrition values are nonnegative and below 100,000,000. Reference amounts and servings must be positive. Conversion factors use millionths, with a factor of one for identical units. Division uses BigDecimal with extra precision. Display values use HALF_UP rounding. Unknown nutrients remain null.

Each batch retains its diary date independently of its confirmation time. The timestamp includes the original time zone, offset and ISO 8601 representation. A position field preserves item order. The batch ID serves as the primary key to prevent duplicate writes.

## 002 · Storage and recovery

A single Room database stores normalized search names, dates, references and ordering in indexed columns. Snapshots use JSON. Temporary JPEGs live in the cache. Confirmed JPEGs are keyed by SHA-256 in Media and limited to 512 KiB each. Importing into an empty database in a single SQLite transaction allows images and records to roll back together. External media and merging will require separate generations and an atomic switch.

ZIP v1 contains nutrichad.json and photos/<sha256>.jpg. The Archive class defines the manifest. Export validates the archive before copying it to the selected document. Limits are 64 MiB for JSON, 512 MiB of expanded data and 20,000 attachments. Images are read individually. The manifest is parsed in memory, so large imports still need testing on low-memory devices. Restored themes become available without changing the active selection.

## 003 · User interface

Native Compose screens share one Activity. Saved State stores the serialized draft and image IDs. Android handles photo and document selection. The app resolves palettes from local JSON. Previews use independent state and never write to Room.

Android string resources provide English and Russian translations. Android selects the language according to device or per-app preferences. Display units are localized independently of the stable unit identifiers in v1 backups.
