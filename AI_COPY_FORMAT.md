# Compact AI Copy format, v1

Only **Share → AI → Copy** uses this format. Share and Save TXT still use the
exact streamed `nutrichad.ai-range` report. The regular day exports and
backup/import contracts are unrelated.

Each clipboard part is an independent, minified, single-line UTF-8 JSON
object. A minimal example:

```json
{"v":1,"basis":"consumed","missing":"-","round":"half-up","id":"example","part":[1,1],"offset":"+03:00","cols":["time","food","qty","unit","kcal","P_g","F_g","C_g","extra"],"sumCols":["kcal","P_g","F_g","C_g"],"days":{"2026-12-27":{"rows":[["08:03","Greek yogurt",150,"g",133,13,0,9,{"fiber_g":0.2,"meal":"breakfast"}]],"daySum":[133,13,0,9]}}}
```

- A row is for the logged amount, not per 100 g or per serving. Amount and
  recorded extras keep their precision; only kcal, P, F and C are rounded
  half-up. A dash in those four columns or the day sum means unknown, while
  numeric zero remains zero. The final row object is omitted when empty;
  absent extra fields mean unknown, not zero. Extra nutrient keys include their
  units (e.g. `fiber_g`, `caffeine_mg`, `sodium_mg`, `vitamin_d_ug`).
  `meal` is present only for a group stored explicitly on the diary entry.
- The outer day key is the assigned diary date. Interpret an `HH:mm` row time
  on that date and at the packet's declared `offset`. A different local date
  or offset uses a complete ISO offset timestamp; the diary date does not move.
- `daySum` is the rounded total of **unrounded** logged amounts, not the sum
  of displayed rounded rows. `partial` lists columns with some known data
  and some unknown coverage. An entirely unknown column is just a dash.
  Status `empty` means no diary rows; `compacted` means only aggregate data
  survives; `mixed` indicates an aggregate plus later logged foods. Aggregates
  contribute to the total but are never emitted as a fabricated food row.
- A packet-local `foods` dictionary is optional. When used, `cols` has
  `food_id` instead of `food`, and the numeric identifier is the zero-based
  index in that packet's `foods`. This does not deduplicate diary rows.
- Group packets by their frozen `id`, check the shared total, and read
  `part` as `[index,total]` with 1-based indices. Append rows for the same
  date in part order. `daySum`, `partial` and any status are emitted only
  in that date's terminal fragment. A terminal fragment can contain just
  the day metadata.
- Each final part stays at or below 3,500 UTF-16 code units and the separate
  96 KiB clipboard byte safety cap. The app allows at most 24 parts per
  export. These are app limits, not a guarantee of any external field's
  limit. If this path cannot carry the whole range, use Share or Save TXT;
  a successful clipboard export never silently drops rows.

Food names are normalized only in this export (NFC, trimmed, with Unicode
whitespace collapsed); the underlying diary, speech/script marks, punctuation,
emoji and product names remain unmodified. No media, local paths, account
details, or database identifiers are exported.
