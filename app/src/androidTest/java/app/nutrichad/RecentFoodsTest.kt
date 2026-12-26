package app.nutrichad

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentFoodsTest {
    @Test fun calendarWindowPreservesDiaryAndTotals() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, Local::class.java).build()
        try {
            val store = Store(db, context.cacheDir)
            val today = LocalDate.of(2026, 4, 30)
            val cutoff = LocalDate.of(2026, 2, 28)
            fun log(date: LocalDate, id: String, grams: Long = 100) {
                val product = Product(id, "Rice", Portion(100*SCALE, "г"), Nutrients(120*SCALE, null, null, null))
                val draft = store.diary.open(date)
                store.confirm(draft.copy(changes=listOf(product), items=listOf(Item(product, Portion(grams*SCALE, "г")))))
            }
            log(cutoff.minusDays(1), "old")
            log(cutoff, "first")
            log(today, "second", 150)
            log(today.minusDays(1), "second")
            log(today.plusDays(1), "future")
            val before = store.history()
            val totals = store.totals(today)
            val recent = store.recentFoods(today)
            assertEquals(listOf("second", "first"), recent.map { it.snapshot.id })
            assertEquals(150*SCALE, recent.first().portion.amount)
            assertEquals(before, store.history())
            assertEquals(totals, store.totals(today))
        } finally {
            db.close()
        }
    }
}
