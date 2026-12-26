package app.nutrichad

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {
    private fun row(id: String, iso: String, grams: Long = 100, key: String? = null): DiaryRow {
        val ms = Instant.parse(iso).toEpochMilli()
        val batch = Batch("batch-$ms", iso.take(10), ms, "UTC", "Z", iso)
        val food = Product(id, "Yogurt", Portion(100*SCALE, "г"),
            Nutrients(60*SCALE, null, null, null), providerKey = key)
        return batch to Entry("line-$ms", batch.id, 0, Item(food, Portion(grams*SCALE, "г")))
    }

    @Test fun latestPortionWinsWithoutChangingDiary() {
        val early = row("a", "2026-01-03T08:00:00Z")
        val late = row("a", "2026-01-03T17:00:00Z", 150)
        val diary = mutableListOf(early, late)
        assertEquals(listOf(late), latestFoods(diary))
        assertEquals(listOf(early, late), diary)
    }

    @Test fun distinctIdsWithSameNameRemainInNewestFirstOrder() {
        val a = row("a", "2026-01-02T19:00:00Z")
        val b = row("b", "2026-01-04T09:00:00Z")
        val c = row("c", "2026-01-04T08:00:00Z")
        assertEquals(listOf(b, c, a), latestFoods(listOf(a, b, c)))
    }

    @Test fun repeatedProviderFoodKeepsLatestSnapshot() {
        val old = row("first", "2026-01-01T08:00:00Z", key = "fs/7")
        val new = row("second", "2026-01-02T08:00:00Z", key = "fs/7")
        val local = row("fs/7", "2026-01-01T10:00:00Z")
        assertEquals(listOf(new, local), latestFoods(listOf(new, old, local)))
    }
}
