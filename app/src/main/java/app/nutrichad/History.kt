package app.nutrichad

// Callers select the date window before deduplication. A remote hit can receive
// a fresh snapshot ID each time it is added, but keeps its provider key.
internal fun latestFoods(rows: List<DiaryRow>): List<DiaryRow> =
    rows.sortedWith(compareByDescending<DiaryRow> { it.first.diaryDay }
        .thenByDescending { it.consumedAtMs() }
        .thenByDescending { it.first.createdAtMs }
        .thenByDescending { it.second.position })
        .distinctBy { row ->
            val food = row.second.item.snapshot
            food.providerKey?.let { "provider:$it" } ?: "product:${food.id}"
        }
