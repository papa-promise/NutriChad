package app.nutrichad

import java.time.LocalDate
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class SyncTest {
    @Test fun completedOnlyAndStableAdjustment() {
        val day = LocalDate.parse("2026-01-03")
        val response = """[
            {"id":"a","start_date_local":"2026-01-03T08:00:00","elapsed_time":900,"calories":154},
            {"id":"a","start_date_local":"2026-01-03T08:00:00","elapsed_time":900},
            {"id":"b","start_date_local":"2026-01-03T11:00:00","moving_time":1200},
            {"id":"c","start_date_local":"2026-01-04T08:00:00","elapsed_time":900},
            {"id":"plan","start_date_local":"2026-01-03","category":"WORKOUT"}
        ]"""
        val rows = activities(response,day)
        assertEquals(2,rows.size)
        val s = Settings(goal = 2000,workouts = listOf(rows.first().copy(extra = 100)))
        val once = s.merge(rows)
        assertEquals(once,once.merge(rows))
        assertEquals(2100L,once.target(day.toString()))
    }

    @Test fun actualTotalsOnlyAndNoForeignOverwrite() {
        fun json(s: String) = Json.parseToJsonElement(s).jsonObject
        val p = Product("id","sample",Portion(number("100"),"г"),
            Nutrients(number("130"),number("17"),number("5"),number("2")))
        val items = listOf(Item(p),Item(p,Portion(number("50"),"г")))
        val desired = nutrition(items)
        assertEquals(json("""{"kcalConsumed":195,"protein":25.50,"fatTotal":7.50,"carbohydrates":3.00}"""),desired)
        val remote = json("""{"weight":71,"protein":14,"fatTotal":7.5,"kcalConsumed":100}""")
        val ours = json("""{"protein":10,"kcalConsumed":100}""")
        val first = planNutrition(desired,remote,ours)
        assertEquals(setOf("protein"),first.conflicts)
        assertEquals(setOf("carbohydrates","kcalConsumed"),first.patch.keys)
        assertTrue(planNutrition(desired,JsonObject(remote+first.patch),first.patch).patch.isEmpty())
        val partial = Item(p.copy(nutrients = Nutrients(number("500"),null,null,null)))
        assertEquals(setOf("kcalConsumed"),nutrition(items+partial).keys)
        assertTrue(nutrition(emptyList()).isEmpty())
    }
    @Test fun confirmZeroAndRepeat() {
        val w = Workout("run","2026-01-03","Run",1200,155)
        assertEquals(78,w.suggested(50))
        val s = Settings(goal = 2250,workoutPercent = 50,workouts = listOf(w.copy(confirmed = true)))
        val updated = s.merge(listOf(w.copy(calories = 230)))
        assertEquals(0,updated.workouts.single().suggested(50))
        assertEquals(2250L,updated.target(w.date))
    }

    @Test fun reviewNeverAddsFieldsOrOverwritesNewEdits() {
        fun json(s: String) = Json.parseToJsonElement(s).jsonObject
        val desired = json("""{"protein":10,"kcalConsumed":100,"fatTotal":8}""")
        val old = json("""{"kcalConsumed":80,"fatTotal":12}""")
        val owned = json("""{"kcalConsumed":80}""")
        val review = Review(LocalDate.parse("2026-01-03"),planNutrition(desired,old,owned),old)
        val changed = review.recheck(json("""{"kcalConsumed":300,"protein":5}"""))
        assertTrue(changed.patch.isEmpty())
        assertEquals(setOf("protein","fatTotal","kcalConsumed"),changed.conflicts)
        assertEquals(setOf("protein","kcalConsumed"),review.recheck(old).patch.keys)
    }
}
