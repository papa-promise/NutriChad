# Compact AI Copy format, v1

Only **Share → AI → Copy** uses this format. Share and Save TXT still use the
exact streamed `nutrichad.ai-range` report. The regular day exports and
backup/import contracts are unrelated.

The whole selected range is one independent, minified, single-line UTF-8 JSON
object. A minimal example:

```json
{"v":1,"basis":"consumed","missing":"-","round":"half-up","offset":"+03:00","cols":["time","food","qty","unit","kcal","P_g","F_g","C_g","extra"],"sumCols":["kcal","P_g","F_g","C_g"],"days":{"2026-12-27":{"rows":[["08:03","Greek yogurt",150,"g",133,13,0,9,{"fiber_g":0.2,"meal":"breakfast"}]],"daySum":[133,13,0,9]}}}
```

- A row is for the logged amount, not per 100 g or per serving. Amount and
  recorded extras keep their precision; only kcal, P, F and C are rounded
  half-up. A dash in those four columns or the day sum means unknown, while
  numeric zero remains zero. The final row object is omitted when empty;
  absent extra fields mean unknown, not zero. Extra nutrient keys include their
  units (e.g. `fiber_g`, `caffeine_mg`, `sodium_mg`, `vitamin_d_ug`).
  `meal` is present only for a group stored explicitly on the diary entry.
- The outer day key is the assigned diary date. Interpret an `HH:mm` row time
  on that date and at the declared `offset`. A different local date or offset
  uses a complete ISO offset timestamp; the diary date does not move.
- `daySum` is the rounded total of **unrounded** logged amounts, not the sum
  of displayed rounded rows. `partial` lists columns with some known data
  and some unknown coverage. An entirely unknown column is a dash.
  Dates without any diary records are omitted; an entirely empty range has
  `"days":{}`. `compacted` means only aggregate data survives; `mixed` indicates
  an aggregate plus later logged foods. Aggregates contribute to the total but
  are never emitted as a fabricated food row. Share and Save TXT also omit
  dates with no records while retaining the selected start and end dates;
  if the range has no records, the exact report uses `"days":[]`.
- A `foods` dictionary is optional. When used, `cols` has `food_id` instead
  of `food`, and the numeric identifier is the zero-based index in `foods`.
  It is used only if it makes the whole export smaller and lets it fit. This
  does not deduplicate diary rows.
- The final payload must stay at or below 3,500 UTF-16 code units and the
  separate 96 KiB clipboard byte safety cap. These are app limits, not a
  guarantee of any external field's limit. If the range does not fit, the app
  copies nothing and leaves the previous clipboard contents unchanged.
  Share and Save TXT remain available for the full range.

Food names are normalized only in this export (NFC, trimmed, with Unicode
whitespace collapsed); the underlying diary, speech/script marks, punctuation,
emoji and product names remain unmodified. No media, local paths, account
details, or database identifiers are exported.
