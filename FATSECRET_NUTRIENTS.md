# What can NutriChad import from FatSecret?

Scope: Android direct food lookup. Text search uses JSON; selection and a resolved barcode use the same XML detail adapter. A barcode response without a remote ID can instead contain a flat food row. The optional proxy returns descriptions only, not a structured nutrition panel. No account data was used in this audit.

## Per-portion mapping

These are the *app’s accepted fields and expected units*, not a claim that the service supplies every field for every food, or that its numeric fields always use these units. Each listed prefix takes the suffix `PerPortion` (case-insensitive; underscores ignored in flat keys).

| Diary/export nutrient | Input prefix | Expected unit |
|---|---|---|
| Energy | energy | kcal |
| Protein | protein | g |
| Fat | fat | g |
| Carbohydrate | carbohydrate | g |
| Alcohol | alcohol | g |
| Fiber | fiber | g |
| Sugars | sugar | g |
| Salt | salt | g |
| Sodium | sodium | mg |
| Saturated fat | saturatedFat | g |
| Polyols | none verified; no remote mapping | g |
| Potassium | potassium | mg |
| Calcium | calcium | mg |
| Magnesium | magnesium | mg |
| Iron | iron | mg |
| Vitamin D | vitaminD | µg |
| Vitamin C | vitaminC | mg |
| Vitamin B12 | vitaminB12 | µg |
| Caffeine | caffeine | mg |

The four macros/energy also support legacy flat alternatives (`calories/kcal`, `protein`, `fat`, `carbohydrate/carbs`); the adapter does not extract nutrients from names or descriptions. Salt and sodium are independent fields. No inference from product names, percentage daily value, IU, or unknown unit. No matching absolute field means unknown, not zero. A bare supported scalar uses the existing adapter's implicit unit; the upstream unit is not independently established by synthetic tests. A plain number with a sibling unit or a different upstream field shape requires a real sanitized example before extending the mapping. Do not mix search/detail values across incompatible portions. Per-portion macros may themselves be missing.

## Trace and regressions

* Known gaps on the audited baseline: extras-only products were discarded even though the diary supports them; Use serving could select a search summary before detail arrived; detail replaced nutrients from search even for an identical measured basis. A nested single percentage or a unit-marked XML scalar could be flattened into an apparent absolute value. The regression fixtures exercise synthetic input for these reproducible cases, not captured upstream responses.
* Editor and My Foods preserve nutrients per **base**. Selecting a different amount computes consumed nutrients once (e.g. 2.5 mg iron/100 g × 80 g = 2 mg); it does not overwrite the saved card. Portion options provide amount/gram equivalents, not independent nutrient profiles.
* The app stores the product and logged snapshot with the same indexed extras map. Diary nutrient totals retain known contributions and flag partial coverage as implemented; caffeine is an existing special case. Daily/AI compact JSON stores known extra values on each food row; its daySum is **macros only** by design. A missing extra is omitted, unlike an explicit zero. Physical values remain unrounded internally.
* This does **not** establish that the specific tablet in issue #67 returns absolute iron for its selected serving. The repository has no sanitized real response for it. To complete source coverage, compare redacted search/detail for that ID and one serving of a known iron/vitamin/mineral food, with raw unit/basis kept; repeat for a barcode and for a fiber/caffeine food. If FatSecret supplies only %DV or nothing, leave the field blank. Do not publish cookies, credentials, raw account logs or diary records.

## Public cross-check (not an API capture)

The [FatSecret brewed coffee label](https://android.fatsecret.com/calories-nutrition/usda/coffee-%28brewed-from-grounds%29) lists **0.02 mg iron** but **0% DV** for one cup. It separately lists 5 mg calcium and 116 mg potassium. Compare those absolute values when checking that serving; "0%" must not turn into zero milligrams. A public label and a manufacturer’s ingredient list do not establish which keys, units or values are in the mobile payload.
